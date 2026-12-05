/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.database.library.OfflineWantedRow
import com.nextcloud.photos.core.domain.offline.OfflineDownload
import com.nextcloud.photos.core.domain.offline.OfflinePlanner
import com.nextcloud.photos.core.domain.offline.OfflineStored
import com.nextcloud.photos.core.domain.offline.OfflineWanted
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A running offline pass: how many of its downloads are done. */
data class OfflineProgress(val done: Int, val total: Int)

/** How a pass ended. */
enum class OfflineOutcome {
    /** Everything wanted is on the device (files that failed for good are left out). */
    DONE,

    /** The connection or the server failed for now: run again later. */
    RETRY,
}

/**
 * One offline pass for an account (SPEC §7.19, as iOS `OfflineManager.syncPins`):
 * - pinned albums are read from the server (AL-8); copies are only removed when that worked for all of them;
 * - pins of files the index no longer has are dropped (the library sync removes files only after its mass-delete
 *   guard, so that is what the server said), and of albums the server no longer lists;
 * - [OfflinePlanner] decides what to download and remove: new pins, files whose ETag changed on the server (a newer
 *   version), and a changed quality setting;
 * - each file downloads into a partial file and replaces the old copy only when complete;
 * - when pins were added meanwhile, the pass goes on with them.
 * Network constraints (Wi-Fi only) are the job's ([OfflineScheduler]); a connection problem ends the pass with
 * [OfflineOutcome.RETRY], the files done so far stay.
 */
@Singleton
class OfflineSync @Inject constructor(
    private val databases: LibraryDatabases,
    private val store: OfflineStore,
    private val downloader: OfflineDownloader,
    private val settings: SettingsRepository,
    private val albums: OfflineAlbumRefresher,
) {
    private val locks = ConcurrentHashMap<AccountId, Mutex>()
    private val running = MutableStateFlow<Map<AccountId, OfflineProgress>>(emptyMap())

    /** The running pass's progress, null while none runs. */
    fun progress(account: AccountId): Flow<OfflineProgress?> = running.map { it[account] }

    suspend fun run(account: Account): OfflineOutcome = locks.getOrPut(account.id) { Mutex() }.withLock {
        try {
            pass(account)
        } finally {
            running.update { it - account.id }
        }
    }

    private suspend fun pass(account: Account): OfflineOutcome {
        val dao = databases.get(account.id).offlineDao()
        val attempted = HashSet<Pair<OfflineDownload, String>>()
        var done = 0
        // Pinned albums are read from the server first: new photos come, removed ones go (AL-8). Copies are removed
        // only when every pinned album's content is what the server said, never because rows are missing here.
        val pinnedAlbums = dao.pinnedAlbums()
        val albumsVerified = pinnedAlbums.isEmpty() || albums.refresh(account, pinnedAlbums)
        while (true) {
            val dropped = dao.deleteOrphanPins()
            if (dropped > 0) PhotosLog.i(TAG, "Dropped $dropped offline pins of files no longer in the library")
            val wanted = dao.wanted()
            val quality = settings.settings.first().offlineQuality
            val plan = OfflinePlanner.plan(
                wanted = wanted.map { OfflineWanted(it.fileId, it.etag, MediaKind.valueOf(it.kind), it.hasPreview) },
                stored = dao.files().map { OfflineStored(it.fileId, it.etag, it.quality.toQuality(), it.bytes) },
                quality = quality,
            )
            if (albumsVerified && dao.unknownAlbums() == 0) store.remove(account.id, plan.removals)
            val rows = wanted.associateBy { it.fileId }
            // Each version is tried once per pass: a file that fails for good waits for the next pass.
            val todo = plan.downloads.filter { download ->
                attempted.add(download to rows.getValue(download.fileId).etag)
            }
            if (todo.isEmpty()) return OfflineOutcome.DONE
            val total = done + todo.size
            for (download in todo) {
                running.update { it + (account.id to OfflineProgress(done, total)) }
                if (!download(account, rows.getValue(download.fileId), download.quality)) return OfflineOutcome.RETRY
                done++
            }
        }
    }

    /** Downloads one file; false when the connection or server failed for now (the pass stops). */
    private suspend fun download(account: Account, row: OfflineWantedRow, quality: OfflineQuality): Boolean {
        val partial = store.partialFile(account.id, row.fileId)
        val target = OfflineTarget(row.fileId, row.path, row.name, row.etag)
        return try {
            downloader.download(account, target, quality, partial)
            val extension = row.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
            store.store(account.id, row.fileId, row.etag, quality, extension, partial)
            true
        } catch (e: CancellationException) {
            partial.delete()
            throw e
        } catch (e: NetworkException) {
            partial.delete()
            val transient = e.failure == NetworkFailure.UNREACHABLE || (e.httpStatus ?: 0).isTransient()
            PhotosLog.w(TAG, "Offline download failed (HTTP ${e.httpStatus}, ${e.failure})")
            !transient
        } catch (e: java.io.IOException) {
            partial.delete()
            PhotosLog.w(TAG, "Offline copy could not be stored", e)
            true
        }
    }

    private fun Int.isTransient() = this >= HTTP_SERVER_ERROR || this == HTTP_LOCKED || this == HTTP_TOO_MANY

    private fun String.toQuality() = OfflineQuality.entries.firstOrNull { it.name == this } ?: OfflineQuality.ORIGINALS

    private companion object {
        const val TAG = "OfflineSync"
        const val HTTP_LOCKED = 423
        const val HTTP_TOO_MANY = 429
        const val HTTP_SERVER_ERROR = 500
    }
}
