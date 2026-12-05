/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.OfflineFileEntity
import com.nextcloud.photos.core.database.library.OfflinePinEntity
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.OfflineQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A copy kept for offline use: the file on the device, which version of the photo it is and in which quality. */
data class OfflineCopy(val file: File, val etag: String, val quality: OfflineQuality)

/** An album made available offline: its photos and the bytes of those on the device. */
data class OfflineAlbum(val id: Long, val name: String, val items: Int, val bytes: Long)

/** How much an account keeps offline (Settings › Storage, SPEC §7.19). */
data class OfflineUsage(val wanted: Int = 0, val files: Int = 0, val bytes: Long = 0, val pending: Int = 0)

/**
 * The files an account keeps for offline use (SPEC §7.19, as iOS `OfflineManager`): what the user made available
 * offline (pins) and the copies in files/accounts/<id>/offline. That folder is outside the caches, so a cache trim or
 * "Clear cache" never touches it, it is not in Android backup (only the settings file is, SPEC §12), and it goes with
 * the account ([AccountStorage]). Downloads are done by [OfflineSync] in a WorkManager job ([OfflineScheduler]).
 */
@Suppress("TooManyFunctions") // pins and copies of files and albums: one owner for the folder and both tables
@Singleton
class OfflineStore @Inject constructor(
    private val databases: LibraryDatabases,
    private val storage: AccountStorage,
    private val scheduler: OfflineScheduler,
    private val clock: Clock,
) {
    fun directory(account: AccountId): File = File(storage.filesDir(account), DIRECTORY)

    /** "Make available offline": the files are downloaded by the next offline pass, started now. */
    suspend fun pin(account: AccountId, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        val now = clock.millis()
        databases.get(account).offlineDao()
            .upsertPins(fileIds.distinct().map { OfflinePinEntity(OfflinePinEntity.KIND_FILE, it, now) })
        scheduler.schedule(account)
    }

    /** "Remove from offline": the copies go at once, unless something else still keeps the file offline. */
    suspend fun unpin(account: AccountId, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        unpin(account, OfflinePinEntity.KIND_FILE, fileIds, candidates = fileIds)
    }

    /** "Make available offline" on an album (AL-8): its photos, kept in step with the album by each pass. */
    suspend fun pinAlbum(account: AccountId, albumId: Long) {
        databases.get(account).offlineDao()
            .upsertPins(listOf(OfflinePinEntity(OfflinePinEntity.KIND_ALBUM, albumId, clock.millis())))
        scheduler.schedule(account)
    }

    /** "Remove from offline" on an album: its photos go, except those kept offline otherwise. */
    suspend fun unpinAlbum(account: AccountId, albumId: Long) {
        val items = databases.get(account).albumItemDao().fileIds(albumId)
        unpin(account, OfflinePinEntity.KIND_ALBUM, listOf(albumId), candidates = items)
    }

    fun observeAlbumPinned(account: AccountId, albumId: Long): Flow<Boolean> =
        databases.get(account).offlineDao().observeAlbumPinned(albumId).distinctUntilChanged()

    /** The albums made available offline with their size (Settings › Storage). */
    fun albums(account: AccountId): Flow<List<OfflineAlbum>> = databases.get(account).offlineDao().observeAlbums()
        .map { rows -> rows.map { OfflineAlbum(it.id, it.name, it.items, it.bytes) } }
        .distinctUntilChanged()

    /**
     * Drops the pins and deletes the copies of [candidates] nothing else keeps. Only when the content of every other
     * pinned album is known (as iOS): a copy is never deleted because rows are merely missing here; the next pass that
     * has read the albums from the server removes what is left over.
     */
    private suspend fun unpin(account: AccountId, kind: String, targets: List<Long>, candidates: List<Long>) {
        val db = databases.get(account)
        val dao = db.offlineDao()
        val removed = db.withTransaction {
            dao.deletePins(kind, targets)
            if (dao.unknownAlbums() > 0) return@withTransaction emptyList()
            val stillWanted = dao.wanted().mapTo(HashSet()) { it.fileId }
            candidates.filterNot { it in stillWanted }
        }
        remove(account, removed)
    }

    /** "Remove all offline files" (Settings › Storage): pins and copies. */
    suspend fun removeAll(account: AccountId) {
        databases.get(account).offlineDao().deleteAll()
        withContext(Dispatchers.IO) {
            directory(account).deleteRecursively()
        }
    }

    /** Which of [fileIds] the user made available offline. */
    suspend fun pinned(account: AccountId, fileIds: List<Long>): Set<Long> =
        fileIds.chunked(SQL_CHUNK).flatMapTo(HashSet()) { databases.get(account).offlineDao().pinnedFiles(it) }

    fun observePinned(account: AccountId, fileId: Long): Flow<Boolean> =
        databases.get(account).offlineDao().observePinned(fileId).distinctUntilChanged()

    /** The copy of [fileId] on the device, whatever its version; null when there is none. */
    suspend fun copy(account: AccountId, fileId: Long): OfflineCopy? =
        databases.get(account).offlineDao().file(fileId)?.toCopy(account)

    fun observeCopy(account: AccountId, fileId: Long): Flow<OfflineCopy?> =
        databases.get(account).offlineDao().observeFile(fileId).map { it?.toCopy(account) }.distinctUntilChanged()

    fun usage(account: AccountId): Flow<OfflineUsage> = databases.get(account).offlineDao().observeTotals()
        .map { OfflineUsage(it.wanted, it.files, it.bytes, it.pending) }
        .distinctUntilChanged()

    /** Where a download goes before [store] moves it into place. */
    internal fun partialFile(account: AccountId, fileId: Long): File =
        File(directory(account).apply { mkdirs() }, "$fileId$PARTIAL")

    /** Keeps [downloaded] as the copy of [fileId] in [etag]/[quality], replacing an older one. */
    internal suspend fun store(
        account: AccountId,
        fileId: Long,
        etag: String,
        quality: OfflineQuality,
        extension: String,
        downloaded: File,
    ) {
        val dao = databases.get(account).offlineDao()
        val name = fileName(fileId, etag, quality, extension)
        withContext(Dispatchers.IO) {
            val target = File(directory(account), name)
            if (!downloaded.renameTo(target)) throw IOException("Could not store the offline copy")
            val old = dao.file(fileId)
            dao.upsertFile(
                OfflineFileEntity(fileId, etag, quality.name, name, target.length(), clock.millis()),
            )
            if (old != null && old.fileName != name) File(directory(account), old.fileName).delete()
        }
    }

    /** Deletes the copies of [fileIds] and their rows. */
    internal suspend fun remove(account: AccountId, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        val dao = databases.get(account).offlineDao()
        withContext(Dispatchers.IO) {
            fileIds.chunked(SQL_CHUNK).forEach { chunk ->
                val rows = dao.files().filter { it.fileId in chunk }
                dao.deleteFiles(chunk)
                rows.forEach { File(directory(account), it.fileName).delete() }
            }
        }
    }

    private fun OfflineFileEntity.toCopy(account: AccountId): OfflineCopy? {
        val file = File(directory(account), fileName)
        if (!file.exists()) return null
        val quality = OfflineQuality.entries.firstOrNull { it.name == quality } ?: return null
        return OfflineCopy(file, etag, quality)
    }

    private fun fileName(fileId: Long, etag: String, quality: OfflineQuality, extension: String): String {
        val suffix = if (quality == OfflineQuality.LARGE_PREVIEWS) PREVIEW_SUFFIX else extension
        return "$fileId-${etag.filter(Char::isLetterOrDigit)}$suffix"
    }

    internal companion object {
        const val DIRECTORY = "offline"
        const val PARTIAL = ".part"
        const val PREVIEW_SUFFIX = "-preview.jpg"

        /** SQLite's limit of bound parameters is 999 on older Androids. */
        const val SQL_CHUNK = 900
    }
}
