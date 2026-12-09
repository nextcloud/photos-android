/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditPresetFile
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.ClientCredentials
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The user's own edit presets (SPEC §7.16, as iOS `EditPresetLibrary`, docs/EDIT-FORMAT.md §5): kept on the device and
 * in the user's files as `/.nextcloud-photos/edit-presets.json`, shared with the iOS app. Two devices that changed
 * presets at the same time are merged preset by preset: the later change of each wins, a removal included.
 *
 * Synced when the editor opens, after a change, and with the library's sync at most every 15 minutes.
 */
@Singleton
class EditPresetLibrary(
    private val storage: AccountStorage,
    private val credentials: AccountCredentialsProvider,
    private val files: SharedFileService,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    @Inject
    constructor(
        storage: AccountStorage,
        credentials: AccountCredentialsProvider,
        files: SharedFileService,
        clock: Clock,
    ) : this(storage, credentials, files, clock, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    /** What this device keeps: the presets file as last merged, the server's version and whether ours must go up. */
    @Serializable
    internal data class Stored(
        val presets: String? = null,
        val serverEtag: String? = null,
        val pending: Boolean = false,
    )

    private class AccountPresets(stored: Stored) {
        var presets: List<EditPreset> = stored.presets?.let(EditPresetFile::decode).orEmpty()
        var serverEtag: String? = stored.serverEtag
        var pending: Boolean = stored.pending
        var lastSync: Instant? = null
        val current = MutableStateFlow(presets)
        val lock = Mutex()
    }

    private val accounts = ConcurrentHashMap<AccountId, AccountPresets>()

    /** The user's presets (not removed ones), newest first. */
    fun presets(account: AccountId): Flow<List<EditPreset>> = flow {
        emitAll(
            presetsOf(account).current.map { list ->
                list.filter { !it.deleted }.sortedByDescending { it.updatedAt }
            },
        )
    }

    /** Saves a preset (a new one, or one renamed or changed) and sends it. */
    suspend fun save(account: Account, preset: EditPreset) {
        change(account.id) { presets ->
            presets.filter { it.id != preset.id } + preset.copy(updatedAt = now())
        }
        start(account, force = true)
    }

    /** Removes the preset [id] here and on the user's other devices. */
    suspend fun delete(account: Account, id: String) {
        change(account.id) { presets -> presets.filter { it.id != id } + EditPreset.removal(id, now()) }
        start(account, force = true)
    }

    /** Syncs in the background; unless [force]d only when the last sync is [SYNC_INTERVAL] ago or a change waits. */
    fun start(account: Account, force: Boolean = false) {
        scope.launch {
            val state = presetsOf(account.id)
            val recent = state.lastSync?.let { Duration.between(it, clock.instant()) < SYNC_INTERVAL } ?: false
            if (!force && !state.pending && recent) return@launch
            sync(account)
        }
    }

    /** Sends local changes and takes over the other devices'. Errors leave everything for the next sync. */
    suspend fun sync(account: Account) {
        if (account.isDemo) return
        val state = presetsOf(account.id)
        state.lock.withLock {
            state.lastSync = clock.instant()
            try {
                val client = credentials.credentials(account)
                syncLocked(account.id, state, client)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.d(TAG, "Presets not synced", e)
            }
        }
    }

    private suspend fun syncLocked(account: AccountId, state: AccountPresets, client: ClientCredentials) {
        repeat(ATTEMPTS) {
            if (state.pending) {
                try {
                    state.serverEtag = files.write(
                        client,
                        EditPresetFile.PATH,
                        EditPresetFile.encode(state.presets).toByteArray(),
                        state.serverEtag,
                    )
                    state.pending = false
                    persist(account, state)
                    return
                } catch (e: NetworkException) {
                    if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                    // Changed (or made) on another device meanwhile: merge and send again.
                    pull(account, state, client)
                    return@repeat
                }
            }
            val etag = files.folderEtag(client, EditPresetFile.PATH)
            if (etag == null) {
                // No file yet: the first preset makes it.
                state.serverEtag = null
                persist(account, state)
                return
            }
            if (etag == state.serverEtag) return
            pull(account, state, client)
            if (!state.pending) return
        }
    }

    private suspend fun pull(account: AccountId, state: AccountPresets, client: ClientCredentials) {
        val file = files.read(client, EditPresetFile.PATH)
        val remote = file?.data?.decodeToString()?.let(EditPresetFile::decode).orEmpty()
        val merged = EditPreset.merge(state.presets, remote)
        // Something of this device's is not on the server yet: it goes out with the next write.
        state.pending = state.pending || merged.map { it.id to it.updatedAt }.toSet() !=
            remote.map { it.id to it.updatedAt }.toSet()
        state.presets = merged
        state.serverEtag = file?.etag
        state.current.value = merged
        persist(account, state)
    }

    private suspend fun change(account: AccountId, update: (List<EditPreset>) -> List<EditPreset>) {
        val state = presetsOf(account)
        state.lock.withLock {
            state.presets = update(state.presets)
            state.pending = true
            state.current.value = state.presets
            persist(account, state)
        }
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private suspend fun presetsOf(account: AccountId): AccountPresets = accounts[account] ?: withContext(io) {
        val stored = runCatching { json.decodeFromString(Stored.serializer(), file(account).readText()) }
            .getOrNull() ?: Stored()
        accounts.getOrPut(account) { AccountPresets(stored) }
    }

    private suspend fun persist(account: AccountId, state: AccountPresets) = withContext(io) {
        runCatching {
            val stored = Stored(EditPresetFile.encode(state.presets), state.serverEtag, state.pending)
            val file = file(account)
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(Stored.serializer(), stored))
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the presets", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    private companion object {
        const val FILE_NAME = "edit-presets.json"
        const val ATTEMPTS = 3
        const val HTTP_PRECONDITION_FAILED = 412
        const val TAG = "EditPresetLibrary"
        val SYNC_INTERVAL: Duration = Duration.ofMinutes(15)
        val json = Json { ignoreUnknownKeys = true }
    }
}
