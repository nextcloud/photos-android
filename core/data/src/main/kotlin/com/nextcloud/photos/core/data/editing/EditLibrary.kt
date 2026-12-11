/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.OrphanRecipes
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileIdLookupService
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.SharedFileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** What the server and this device have of one photo's edit. */
sealed interface StoredEdit {
    /** No edit: the original. */
    data object None : StoredEdit

    data class Recipe(val recipe: EditRecipe) : StoredEdit

    /** Written by a newer app version: shown as the original, and not overwritten without asking (EDIT-FORMAT §3.1). */
    data class NewerFormat(val version: Int) : StoredEdit
}

/** What one look for orphaned recipes did (as iOS `EditLibrary.OrphanReport`). */
data class OrphanReport(
    /** Not looked at: the last look was less than a day ago. */
    val skipped: Boolean = false,
    /** Recipes whose photo the index does not know. */
    val candidates: Int = 0,
    /** Recipes seen orphaned, waiting for the grace period. */
    val waiting: Int = 0,
    val removed: Set<Long> = emptySet(),
)

/**
 * The edit recipes of each account (SPEC §7.16, as iOS `EditLibrary`): kept on the device and synced with the
 * user's Nextcloud, one file per photo at `/.nextcloud-photos/edits/<fileId>.json` (photos-apple `EDIT-FORMAT.md`).
 *
 * - **Shown at once:** a saved edit is in [recipes] before it reaches the server; offline changes go up with the next
 *   sync (after every library sync, [start]).
 * - **ETag-safe:** a recipe is replaced only with `If-Match` of the version this device knows (`If-None-Match: *` for
 *   a new one), and reverting deletes it the same way. When another device changed it meanwhile (412), the edit with
 *   the later `updatedAt` wins; the server keeps the replaced one in its versions.
 * - **Pull:** the folder's ETag first (depth 0); only when it changed, its listing (depth 1) and the recipes whose
 *   ETag changed. A recipe that disappeared was reverted on another device.
 */
@Singleton
@Suppress("TooManyFunctions") // reading, changing and the steps of the sync of one store
class EditLibrary(
    private val storage: AccountStorage,
    private val credentials: AccountCredentialsProvider,
    private val files: SharedFileService,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** Where the recipes are read and written on the device. */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    @Inject
    constructor(
        storage: AccountStorage,
        credentials: AccountCredentialsProvider,
        files: SharedFileService,
        clock: Clock,
    ) : this(storage, credentials, files, clock, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    @Serializable
    internal enum class Pending { UPLOAD, DELETE }

    /**
     * One photo's recipe as this device has it: [data] is the file (also one of a newer format, kept so it is not
     * lost; null after a revert), [serverEtag] the server's version it is based on.
     */
    @Serializable
    internal data class Entry(
        val data: String? = null,
        val serverEtag: String? = null,
        val pending: Pending? = null,
        /** When the user reverted (epoch seconds), to compare with another device's `updatedAt`. */
        val revertedAt: Long? = null,
        /** Counted up with every local change: an upload finishing after another change does not mark it sent. */
        val generation: Int = 0,
    )

    /**
     * @param orphans recipes whose photo was found gone for good, with when (epoch seconds) that was first seen
     * @param orphansCheckedAt the last look for orphaned recipes that got an answer (epoch seconds)
     */
    @Serializable
    internal data class Stored(
        val entries: Map<Long, Entry> = emptyMap(),
        val folderEtag: String? = null,
        val orphans: Map<Long, Long> = emptyMap(),
        val orphansCheckedAt: Long? = null,
    )

    private class AccountEdits(stored: Stored) {
        var stored = stored
        val recipes = MutableStateFlow(effective(stored))
        val lock = Mutex()
        val syncing = Mutex()
    }

    private val accounts = ConcurrentHashMap<AccountId, AccountEdits>()

    /** The edits every view shows, by file id: recipes this app applies (not those of a newer format). */
    fun recipes(account: AccountId): Flow<Map<Long, EditRecipe>> = flow { emitAll(edits(account).recipes) }

    /** The edit shown for [fileId] right now; null for the original (or before the account's recipes were read). */
    fun recipe(account: AccountId, fileId: Long): EditRecipe? = accounts[account]?.recipes?.value?.get(fileId)

    /** What is stored for [fileId], including a recipe of a newer format (which is not shown). */
    suspend fun stored(account: AccountId, fileId: Long): StoredEdit {
        val data = edits(account).stored.entries[fileId]?.data ?: return StoredEdit.None
        return when (val result = EditRecipe.decode(data)) {
            is EditRecipe.Companion.Result.Read -> StoredEdit.Recipe(result.recipe)

            is EditRecipe.Companion.Result.Failed -> when (val failure = result.failure) {
                is EditRecipe.Failure.NewerFormat -> StoredEdit.NewerFormat(failure.version)
                EditRecipe.Failure.NotARecipe -> StoredEdit.None
            }
        }
    }

    /**
     * Saves an edit of [fileId], replacing its previous one; it shows at once and goes to the server in the
     * background. A recipe that changes nothing reverts the photo instead.
     */
    suspend fun save(account: Account, fileId: Long, recipe: EditRecipe) {
        if (recipe.isIdentity) {
            revert(account, fileId)
            return
        }
        change(account.id) { stored ->
            val entry = stored.entries[fileId] ?: Entry()
            stored.with(
                fileId,
                entry.copy(
                    data = recipe.encode(),
                    pending = Pending.UPLOAD,
                    revertedAt = null,
                    generation = entry.generation + 1,
                ),
            )
        }
        start(account, pull = false)
    }

    /** Back to the original: the photo's recipe is removed here and on the server. */
    suspend fun revert(account: Account, fileId: Long) {
        change(account.id) { stored ->
            val entry = stored.entries[fileId] ?: return@change stored
            if (entry.serverEtag == null) {
                stored.without(fileId)
            } else {
                stored.with(
                    fileId,
                    entry.copy(
                        data = null,
                        pending = Pending.DELETE,
                        revertedAt = clock.instant().epochSecond,
                        generation = entry.generation + 1,
                    ),
                )
            }
        }
        start(account, pull = false)
    }

    /** Runs [sync] in the background: a library sync does not wait for it. */
    fun start(account: Account, pull: Boolean = true) {
        scope.launch { sync(account, pull) }
    }

    /**
     * Sends what changed here, then (with [pull]) takes over what changed on the server. Errors (offline, server
     * errors) leave everything as it is for the next sync.
     */
    suspend fun sync(account: Account, pull: Boolean = true) {
        if (account.isDemo) return
        val edits = edits(account.id)
        edits.syncing.withLock {
            try {
                val client = credentials.credentials(account)
                push(account.id, client)
                if (pull) pull(account.id, client)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.d(TAG, "Edits not synced", e)
            }
        }
    }

    /**
     * Removes the recipes of photos deleted for good (as iOS `EditLibrary.removeOrphans`, rules in [OrphanRecipes]):
     * at most once a day, only recipes the server has and this device has nothing pending for, whose photo [indexed]
     * does not know, that [lookup] finds neither in the user's files nor in the trash bin, at two looks at least 30
     * days apart. Every search also asks for [canary], a file of the index; when it is not found, or anything fails,
     * nothing is removed and the marks stay. A recipe is deleted with `If-Match` of the version this device knows,
     * so one another device changed meanwhile stays.
     */
    @Suppress("ReturnCount")
    suspend fun removeOrphans(
        account: Account,
        lookup: FileIdLookupService,
        canary: Long,
        indexed: suspend (Set<Long>) -> Set<Long>,
    ): OrphanReport {
        val now = clock.instant().epochSecond
        val edits = edits(account.id)
        if (!OrphanRecipes.isDue(edits.stored.orphansCheckedAt, now)) return OrphanReport(skipped = true)
        return edits.syncing.withLock {
            try {
                lookOrphans(account, lookup, canary, indexed, now)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Orphaned edits not looked at", e)
                OrphanReport()
            }
        }
    }

    private suspend fun lookOrphans(
        account: Account,
        lookup: FileIdLookupService,
        canary: Long,
        indexed: suspend (Set<Long>) -> Set<Long>,
        now: Long,
    ): OrphanReport {
        val stored = edits(account.id).stored
        val settled = stored.entries.filterValues { it.pending == null && it.serverEtag != null }.keys
        val candidates = settled - indexed(settled)
        val plan = if (candidates.isEmpty()) {
            OrphanRecipes.Plan()
        } else {
            val client = credentials.credentials(account)
            val existing = existing(lookup, client, candidates, canary)
            val trashed = if ((candidates - existing).isEmpty()) emptySet() else lookup.trashed(client)
            OrphanRecipes.plan(candidates, existing, trashed, stored.orphans, now)
        }
        val removed = plan.remove.sorted().filter { deleteOrphan(account, it) }.toSet()
        change(account.id) { current ->
            var result = current
            removed.filter { result.entries[it]?.pending == null }.forEach { result = result.without(it) }
            result.copy(
                orphans = plan.marks,
                orphansCheckedAt = now,
                // The folder changed: the next pull lists it again.
                folderEtag = if (removed.isEmpty()) result.folderEtag else null,
            )
        }
        if (removed.isNotEmpty()) PhotosLog.i(TAG, "Removed ${removed.size} edit recipes of photos deleted for good")
        return OrphanReport(candidates = candidates.size, waiting = plan.marks.size, removed = removed)
    }

    /** Which of [candidates] the server finds in the user's files; fails when a search misses the [canary]. */
    private suspend fun existing(
        lookup: FileIdLookupService,
        client: ClientCredentials,
        candidates: Set<Long>,
        canary: Long,
    ): Set<Long> = candidates.sorted().chunked(FileIdLookupService.MAX_IDS - 1).flatMap { chunk ->
        val found = lookup.existing(client, chunk + canary)
        check(canary in found) { "The search did not find the canary" }
        found.intersect(chunk.toSet())
    }.toSet()

    /**
     * Deletes the orphaned recipe of [fileId] on the server, only the version this device knows; false when it is
     * pending here or another device changed it meanwhile (it is looked at again from the start).
     */
    private suspend fun deleteOrphan(account: Account, fileId: Long): Boolean {
        val entry = edits(account.id).stored.entries[fileId] ?: return false
        val etag = entry.serverEtag
        if (entry.pending != null || etag == null) return false
        return try {
            files.delete(credentials.credentials(account), EditRecipe.path(fileId), etag)
            true
        } catch (e: NetworkException) {
            if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
            false
        }
    }

    /** Photos whose change has not reached the server yet. */
    suspend fun pendingCount(account: AccountId): Int =
        edits(account).stored.entries.values.count { it.pending != null }

    private suspend fun push(account: AccountId, client: ClientCredentials) {
        val pending = edits(account).stored.entries.filterValues { it.pending != null }
        for ((fileId, entry) in pending) {
            when (entry.pending) {
                Pending.UPLOAD -> upload(account, client, fileId, entry)
                Pending.DELETE -> delete(account, client, fileId, entry)
                null -> Unit
            }
        }
    }

    private suspend fun upload(account: AccountId, client: ClientCredentials, fileId: Long, entry: Entry) {
        val data = entry.data ?: return
        val path = EditRecipe.path(fileId)
        var ifMatch = entry.serverEtag
        repeat(ATTEMPTS) {
            try {
                val etag = files.write(client, path, data.toByteArray(), ifMatch)
                sent(account, fileId, entry.generation, etag)
                return
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                // Changed (or made) on another device meanwhile: the later edit wins.
                val server = files.read(client, path)
                if (server != null &&
                    !isLater(EditRecipe.decodeOrNull(data)?.updatedAt, server.data.decodeToString())
                ) {
                    takeServers(account, fileId, entry.generation, server.data.decodeToString(), server.etag)
                    return
                }
                ifMatch = server?.etag
            }
        }
    }

    private suspend fun delete(account: AccountId, client: ClientCredentials, fileId: Long, entry: Entry) {
        val path = EditRecipe.path(fileId)
        var ifMatch = entry.serverEtag
        repeat(ATTEMPTS) {
            try {
                files.delete(client, path, ifMatch)
                sent(account, fileId, entry.generation, etag = null)
                return
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                val server = files.read(client, path)
                val revertedAt = entry.revertedAt?.let(Instant::ofEpochSecond)
                if (server != null && !isLater(revertedAt, server.data.decodeToString())) {
                    takeServers(account, fileId, entry.generation, server.data.decodeToString(), server.etag)
                    return
                }
                ifMatch = server?.etag
            }
        }
    }

    /** Ours ([ours], when the user made it) is later than the server's recipe [theirs]; a newer format never is. */
    private fun isLater(ours: Instant?, theirs: String): Boolean {
        val server = EditRecipe.decode(theirs)
        if (server is EditRecipe.Companion.Result.Failed) {
            return server.failure == EditRecipe.Failure.NotARecipe
        }
        val theirTime = (server as EditRecipe.Companion.Result.Read).recipe.updatedAt
        return ours != null && ours > theirTime
    }

    /** The change of [generation] reached the server as [etag] (null: deleted). */
    private suspend fun sent(account: AccountId, fileId: Long, generation: Int, etag: String?) = change(account) {
        val entry = it.entries[fileId] ?: return@change it
        when {
            entry.generation != generation -> it.with(fileId, entry.copy(serverEtag = etag))
            etag == null -> it.without(fileId)
            else -> it.with(fileId, entry.copy(serverEtag = etag, pending = null))
        }
    }

    private suspend fun takeServers(account: AccountId, fileId: Long, generation: Int, data: String, etag: String?) =
        change(account) {
            val entry = it.entries[fileId] ?: Entry()
            if (entry.generation != generation) {
                it.with(fileId, entry.copy(serverEtag = etag))
            } else {
                it.with(fileId, Entry(data = data, serverEtag = etag, generation = entry.generation))
            }
        }

    private suspend fun pull(account: AccountId, client: ClientCredentials) {
        val edits = edits(account)
        val folderEtag = files.folderEtag(client, EditRecipe.FOLDER)
        if (folderEtag != null && folderEtag == edits.stored.folderEtag) return
        val listing = if (folderEtag == null) null else files.list(client, EditRecipe.FOLDER)
        val onServer = listing?.files.orEmpty()
            .mapNotNull { (name, etag) -> EditRecipe.fileIdOf(name)?.let { it to etag } }
            .toMap()
        // Read what changed; recipes changed here meanwhile are left for the next push.
        val read = onServer.filter { (fileId, etag) ->
            val entry = edits.stored.entries[fileId]
            entry?.pending == null && (entry?.serverEtag == null || entry.serverEtag != etag)
        }.mapNotNull { (fileId, _) ->
            files.read(client, EditRecipe.path(fileId))?.let { fileId to it }
        }
        change(account) { stored ->
            var result = stored
            read.forEach { (fileId, file) ->
                val entry = result.entries[fileId]
                if (entry?.pending == null) {
                    result = result.with(
                        fileId,
                        Entry(file.data.decodeToString(), file.etag, generation = entry?.generation ?: 0),
                    )
                }
            }
            // Reverted on another device: the server has no file any more.
            result.entries.filter { (fileId, entry) ->
                entry.pending == null && entry.serverEtag != null && fileId !in onServer
            }.keys.forEach { result = result.without(it) }
            result.copy(folderEtag = listing?.etag)
        }
    }

    private suspend fun change(account: AccountId, update: (Stored) -> Stored) {
        val edits = edits(account)
        edits.lock.withLock {
            val updated = update(edits.stored)
            if (updated == edits.stored) return
            edits.stored = updated
            edits.recipes.value = effective(updated)
            saveLocally(account, updated)
        }
    }

    private suspend fun edits(account: AccountId): AccountEdits = accounts[account] ?: withContext(io) {
        val stored = runCatching { json.decodeFromString(Stored.serializer(), file(account).readText()) }
            .getOrNull() ?: Stored()
        accounts.getOrPut(account) { AccountEdits(stored) }
    }

    private suspend fun saveLocally(account: AccountId, stored: Stored) = withContext(io) {
        runCatching {
            val file = file(account)
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(Stored.serializer(), stored))
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the edits", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    private companion object {
        const val FILE_NAME = "edits.json"
        const val ATTEMPTS = 3
        const val HTTP_PRECONDITION_FAILED = 412
        const val TAG = "EditLibrary"
        val json = Json { ignoreUnknownKeys = true }

        fun Stored.with(fileId: Long, entry: Entry) = copy(entries = entries + (fileId to entry))
        fun Stored.without(fileId: Long) = copy(entries = entries - fileId)

        fun effective(stored: Stored): Map<Long, EditRecipe> = stored.entries.mapNotNull { (fileId, entry) ->
            entry.data?.let(EditRecipe::decodeOrNull)?.let { fileId to it }
        }.toMap()
    }
}
