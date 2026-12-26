/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.cleanup.SimilarScheduler
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.data.editing.EditPresetLibrary
import com.nextcloud.photos.core.data.editing.OrphanRecipeCleanup
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.offline.OfflineScheduler
import com.nextcloud.photos.core.data.people.ContactBirthdays
import com.nextcloud.photos.core.data.sharing.PartnerFolders
import com.nextcloud.photos.core.data.tags.TagSync
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.SyncStateEntity
import com.nextcloud.photos.core.domain.sharing.PartnerShares
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.index.IndexCursor
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.PhotoIndexService
import com.nextcloud.photos.core.network.index.RemotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Why a sync runs; it decides whether a reconciliation is due (iOS §5.4.4). */
enum class SyncReason { LAUNCH, PERIODIC, PULL_TO_REFRESH, SYNC_NOW }

/** Shown in the toolbar (TL-5): running, how far the first indexing got, last success, last failure. */
data class SyncStatus(
    val running: Boolean = false,
    val indexed: Int = 0,
    val initial: Boolean = false,
    val lastSuccess: Long? = null,
    val failure: NetworkFailure? = null,
)

/**
 * Keeps an account's library index in step with the server (SPEC §5.3, as iOS §5.4.3–§5.4.5):
 * - initial sync: keyset pages, newest first, resumable after a restart;
 * - unchanged folder ETag: only the favourites are compared (the favourite flag does not change the ETag);
 * - changed ETag: items modified or uploaded since the last delta (minus 10 min), then a reconciliation that removes
 *   what is gone, at most every 10 minutes unless the user asked;
 * - rows of files with queued operations (outbox) are never overwritten;
 * - the timeline folders (TL-7) are read from the server before each sync; items of folders that left are removed;
 * - folders others shared with the user that the user added (partner sharing, SH-8) are synced like timeline
 *   folders, unless a timeline folder covers them;
 * - the archive folder `/.archive` (SPEC §7.13) is synced like a timeline folder after them, its items are the
 *   archived ones; below the other folders (a timeline folder "/") it is left out;
 * - the capture time zones of new photos are read afterwards ([CaptureOffsets], TL-2);
 * - then the offline files are brought in step: new versions downloaded, removed files deleted (SPEC §7.19);
 * - who has which tag is copied for search, at most every 30 minutes (SPEC §7.10, [TagSync]);
 * - new photos are compared for similar shots in the background, while charging (SPEC §7.15, [SimilarScheduler]);
 * - and the birthdays are read from Contacts once a day (SPEC §7.9, [ContactBirthdays]).
 */
@Singleton
@Suppress("LongParameterList") // the index and what follows a sync (offsets, offline, tags, edits, similar, birthdays)
class LibrarySync @Inject constructor(
    private val databases: LibraryDatabases,
    private val features: ServerFeaturesRepository,
    private val credentialsProvider: AccountCredentialsProvider,
    private val remote: PhotoIndexService,
    private val health: AccountHealth,
    private val clock: Clock,
    /** Started after a successful sync, in the background (TL-2); null in tests that do not need them. */
    private val captureOffsets: CaptureOffsets? = null,
    /** Keeps the offline files in step with the index after a sync (SPEC §7.19); null in tests. */
    private val offline: OfflineScheduler? = null,
    /** Copies who has which tag for search after a sync (SPEC §7.10, SR-3); null in tests. */
    private val tags: TagSync? = null,
    /** Sends and reads the edit recipes after a sync (SPEC §7.16); null in tests. */
    private val edits: EditLibrary? = null,
    /** Syncs the user's edit presets after a sync, at most every 15 minutes (SPEC §7.16); null in tests. */
    private val presets: EditPresetLibrary? = null,
    /** Compares new photos for similar shots, in the background while charging (SPEC §7.15); null in tests. */
    private val similar: SimilarScheduler? = null,
    /** Removes the recipes of photos deleted for good after a sync of the whole library (SPEC §7.16); null in tests. */
    private val orphans: OrphanRecipeCleanup? = null,
    /** Reads the birthdays from Contacts once a day after a sync (SPEC §7.9, as iOS §22.3); null in tests. */
    private val birthdays: ContactBirthdays? = null,
    /** Folders others shared with the user that the user added to the Library (SH-8); null in tests. */
    private val partners: PartnerFolders? = null,
    /** Holds back the syncs of app start until the Library shows the index ([LaunchSyncGate]); null in tests. */
    private val launchGate: LaunchSyncGate? = null,
) {
    private val statuses = MutableStateFlow<Map<AccountId, SyncStatus>>(emptyMap())
    private val locks = ConcurrentHashMap<AccountId, Mutex>()

    fun status(id: AccountId): Flow<SyncStatus> = statuses.map { it[id] ?: SyncStatus() }

    /**
     * Runs one sync; a second call while one runs waits for it. Failures are reported in [status], not thrown. After a
     * successful sync the capture offsets of new photos are read in the background (TL-2).
     */
    suspend fun sync(account: Account, reason: SyncReason): Result<Unit> = if (account.isDemo) {
        // The benchmarks' synthetic library has no server (SPEC §13).
        Result.success(Unit)
    } else {
        // At app start the cached photos show first; a sync the user asked for starts at once.
        if (reason == SyncReason.LAUNCH || reason == SyncReason.PERIODIC) launchGate?.await()
        syncIndex(account, reason).also { result ->
            if (result.isSuccess) {
                captureOffsets?.start(account)
                tags?.start(account)
                edits?.start(account)
                presets?.start(account)
                offline?.librarySynced(account.id)
                similar?.schedule(account.id)
                birthdays?.start(account)
                // Only a sync that walked the whole library can tell which photos are gone (as iOS).
                if (result.getOrDefault(false)) orphans?.afterFullSync(account)
            }
        }.map { }
    }

    /** One sync of the index; true when it walked the whole library (every timeline folder read or reconciled). */
    private suspend fun syncIndex(account: Account, reason: SyncReason): Result<Boolean> =
        locks.getOrPut(account.id) { Mutex() }.withLock {
            update(account.id) { it.copy(running = true, failure = null) }
            val result = runCatching { health.guard(account) { syncAll(account, reason) } }
            val failure = result.exceptionOrNull()?.let { (it as? NetworkException)?.failure ?: NetworkFailure.OTHER }
            result.exceptionOrNull()?.let { PhotosLog.w(TAG, "Sync failed: $failure", it) }
            update(account.id) {
                it.copy(
                    running = false,
                    initial = false,
                    failure = failure,
                    lastSuccess = if (result.isSuccess) clock.instant().epochSecond else it.lastSuccess,
                )
            }
            result
        }

    private suspend fun syncAll(account: Account, reason: SyncReason): Boolean {
        // The timeline folders can change on the server (web app, other devices): read them again, at most hourly
        // unless the user asked for the sync.
        features.refresh(account, force = reason == SyncReason.PULL_TO_REFRESH)
            .onFailure { PhotosLog.w(TAG, "Feature refresh failed; using the stored settings", it) }
        val known = features.observeCurrent(account)?.photos
        val config = known ?: PhotosConfig()
        val credentials = credentialsProvider.credentials(account)
        val db = databases.get(account.id)
        // Folders that left the timeline: forget their sync state and their items. Not on the defaults, which are
        // only a guess while the server's settings are unknown.
        // Partner folders (SH-8) that no timeline folder covers are synced like one.
        val partnerRoots = partners?.settings(account.id)?.first()
            ?.let { PartnerShares.extraRoots(it, config.sourceFolders) }.orEmpty()
        val roots = (config.sourceFolders + partnerRoots + ArchivePaths.ROOT).distinct()
        db.withTransaction {
            db.syncStateDao().deleteOtherRoots(roots)
            if (known != null) {
                val removed = db.syncStateDao().deleteItemsOfOtherRoots(roots)
                if (removed > 0) PhotosLog.i(TAG, "Removed $removed items of former timeline folders")
            }
        }
        val context = SyncContext(account.id, db, credentials, config, reason)
        return roots.map { root -> syncRoot(context, root) }.all { it }
    }

    /** Syncs one timeline folder; true when it was read in full or reconciled (a walk through all of it). */
    private suspend fun syncRoot(context: SyncContext, root: String): Boolean {
        val stateDao = context.db.syncStateDao()
        val state = stateDao.get(root) ?: SyncStateEntity(root, null, null, null, null, null, null)
        // Read the folder ETag before fetching: a change made during the sync is then seen by the next one.
        val etagBefore = remote.folderEtag(context.credentials, root)
        val now = clock.instant().epochSecond
        if (state.lastFullSync == null) {
            initialSync(context, root, state)
            stateDao.upsert(
                state.copy(
                    rootEtag = etagBefore,
                    lastFullSync = now,
                    lastDeltaSync = now,
                    lastReconciliation = now,
                    cursorTime = null,
                    cursorFileIds = null,
                ),
            )
            return true
        }
        val changed = etagBefore != state.rootEtag
        if (changed) {
            deltaSync(context, root, since = (state.lastDeltaSync ?: 0) - DELTA_OVERLAP_SECONDS)
        } else {
            favoritesCheck(context, root)
        }
        val reconcile = reconciliationDue(context.reason, changed, now, state.lastReconciliation)
        val walked = reconcile && reconcile(context, root)
        stateDao.upsert(
            state.copy(
                rootEtag = etagBefore,
                lastDeltaSync = now,
                lastReconciliation = if (reconcile) now else state.lastReconciliation,
            ),
        )
        return walked
    }

    private fun reconciliationDue(reason: SyncReason, changed: Boolean, now: Long, last: Long?): Boolean {
        val age = now - (last ?: 0)
        return when {
            reason == SyncReason.SYNC_NOW -> true
            age >= DAILY_SECONDS -> true
            !changed -> reason == SyncReason.PULL_TO_REFRESH && age >= RECONCILE_INTERVAL_SECONDS
            reason == SyncReason.PERIODIC -> age >= RECONCILE_INTERVAL_SECONDS
            else -> true // launch or pull to refresh after a change
        }
    }

    private suspend fun initialSync(context: SyncContext, root: String, state: SyncStateEntity) {
        update(context.accountId) { it.copy(initial = true) }
        var cursor = state.cursorTime?.let { time -> IndexCursor(time, state.cursorFileIds.orEmpty()) }
        val generation = clock.millis()
        while (true) {
            val page = fetch(context, root, IndexQuery.All, cursor)
            if (page.items.isNotEmpty()) {
                store(context, root, page.items, generation)
                update(context.accountId) { it.copy(indexed = it.indexed + page.items.size) }
            }
            cursor = page.next ?: break
            context.db.syncStateDao().upsert(state.copy(cursorTime = cursor.time, cursorFileIds = cursor.fileIdsAtTime))
        }
    }

    private suspend fun deltaSync(context: SyncContext, root: String, since: Long) {
        val generation = clock.millis()
        pages(context, root, IndexQuery.ChangedSince(since)) { store(context, root, it, generation) }
    }

    private suspend fun favoritesCheck(context: SyncContext, root: String) {
        val remoteFavorites = mutableSetOf<Long>()
        pages(context, root, IndexQuery.Favorites) { page -> page.forEach { remoteFavorites += it.fileId } }
        val dao = context.db.mediaDao()
        val pending = context.db.outboxDao().pendingFileIds().toSet()
        val local = dao.favoriteIds(root).toSet()
        val known = dao.reconcileRows(root).map { it.fileId }.toSet()
        val added = (remoteFavorites - local - pending).filter { it in known }
        val removed = local - remoteFavorites - pending
        if (added.isNotEmpty()) dao.setFavorite(added, true)
        if (removed.isNotEmpty()) dao.setFavorite(removed.toList(), false)
    }

    /**
     * Lists everything again and removes what is gone. A listing that lacks more than half of an index of more than
     * 20 items is not applied (an unmounted storage looks like a mass delete, iOS §5.4.4).
     */
    private suspend fun reconcile(context: SyncContext, root: String): Boolean {
        val generation = clock.millis()
        var listed = 0
        pages(context, root, IndexQuery.All) { page -> listed += store(context, root, page, generation) }
        val dao = context.db.mediaDao()
        // Rows with queued operations stay: an archived photo is in the archive folder before the server moved it.
        dao.markSeen(context.db.outboxDao().pendingFileIds(), generation)
        val known = dao.reconcileRows(root).size
        val missing = known - listed
        if (known > MASS_DELETE_MIN_ITEMS && missing * 2 > known) {
            PhotosLog.w(TAG, "Reconciliation skipped: $missing of $known items missing")
            return false
        }
        val removed = dao.deleteNotSeenSince(root, generation)
        if (removed > 0) PhotosLog.i(TAG, "Reconciliation removed $removed items")
        return true
    }

    private suspend fun pages(
        context: SyncContext,
        root: String,
        query: IndexQuery,
        onPage: suspend (List<RemotePhoto>) -> Unit,
    ) {
        var cursor: IndexCursor? = null
        while (true) {
            val page = fetch(context, root, query, cursor)
            if (page.items.isNotEmpty()) onPage(page.items)
            cursor = page.next ?: return
        }
    }

    private suspend fun fetch(context: SyncContext, root: String, query: IndexQuery, cursor: IndexCursor?) =
        remote.page(context.credentials, root, context.mimeTypes, query, cursor, PAGE_SIZE)

    /** Stores a page and returns how many of its items belong to the timeline. */
    private suspend fun store(context: SyncContext, root: String, page: List<RemotePhoto>, generation: Long): Int {
        val visible = page.filterNot { item -> context.excluded(item.path, root) }
        context.db.withTransaction {
            val pending = context.db.outboxDao().pendingFileIds().toSet()
            context.db.mediaDao().upsertExceptPending(visible.map { it.toEntity(root, generation) }, pending)
            context.db.mediaDao().markSeen(visible.map { it.fileId }, generation)
        }
        return visible.size
    }

    private fun update(id: AccountId, change: (SyncStatus) -> SyncStatus) =
        statuses.update { it + (id to change(it[id] ?: SyncStatus())) }

    private class SyncContext(
        val accountId: AccountId,
        val db: LibraryDatabase,
        val credentials: ClientCredentials,
        config: PhotosConfig,
        val reason: SyncReason,
    ) {
        val mimeTypes = config.imageMimes + config.videoMimes
        private val nomedia = config.nomediaPaths.map { it.trimEnd('/') + "/" }

        /**
         * Files below .nomedia folders are not part of the timeline (§7.11); archived files are only synced from the
         * archive folder (§7.13), not from a timeline folder above it.
         */
        fun excluded(path: String, root: String) =
            nomedia.any { path.startsWith(it) } || (root != ArchivePaths.ROOT && ArchivePaths.isArchived(path))
    }

    private companion object {
        const val TAG = "LibrarySync"
        const val PAGE_SIZE = 1000
        const val DELTA_OVERLAP_SECONDS = 10 * 60L
        const val RECONCILE_INTERVAL_SECONDS = 10 * 60L
        const val DAILY_SECONDS = 24 * 60 * 60L
        const val MASS_DELETE_MIN_ITEMS = 20
    }
}
