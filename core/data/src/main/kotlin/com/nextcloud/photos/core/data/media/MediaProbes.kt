/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toMediaItem
import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.database.library.MediaProbeEntity
import com.nextcloud.photos.core.domain.media.ByteSource
import com.nextcloud.photos.core.domain.media.MotionPhotos
import com.nextcloud.photos.core.domain.media.VideoDuration
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MotionVideo
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.media.HttpByteSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads what the server does not report from the files themselves, with range requests (SPEC §5.4, §6.4): the duration
 * of videos for the grid badge (Nextcloud has no duration; companion `nc:metadata-photos-duration` is not on any server
 * yet, photos-apple SERVER-COMPANION.md §S8) and the embedded video of Android motion photos. Results are stored in the
 * library index per file version, so each file is read once.
 */
@Singleton
class MediaProbes(
    private val databases: LibraryDatabases,
    private val sources: suspend (Account, MediaItem) -> ByteSource,
) {
    @Inject
    constructor(databases: LibraryDatabases, http: AccountHttp) : this(
        databases,
        { account, item -> HttpByteSource(http.client(account), http.davUrl(account, item.path), item.size) },
    )

    /** Files read (or being read) in this run of the app, also those that failed: not tried again until restart. */
    private val attempted = ConcurrentHashMap.newKeySet<String>()
    private val parallel = Semaphore(MAX_PARALLEL)

    /**
     * Reads the headers of the videos and motion photo candidates among [fileIds] that were not read yet, and stores
     * the results in one write (the timeline then shows them).
     */
    suspend fun probe(account: Account, fileIds: Collection<Long>) {
        if (fileIds.isEmpty() || account.isDemo) return
        val database = databases.get(account.id)
        val known = database.mediaProbeDao().probes(fileIds.toList()).associate { it.fileId to it.etag }
        val todo = database.mediaDao().getAll(fileIds.toList())
            .filter { known[it.fileId] != it.etag && isProbed(it) && attempted.add(key(account.id, it)) }
        if (todo.isEmpty()) return
        val results = coroutineScope {
            todo.map { entity -> async { parallel.withPermit { read(account, entity) } } }.awaitAll()
        }.filterNotNull()
        if (results.isNotEmpty()) store(account, results)
    }

    /** The embedded video of a motion photo, read once per version of the photo; null for other photos. */
    suspend fun motionVideo(account: Account, item: MediaItem): MotionVideo? {
        if (!canHoldMotion(item.mimeType) || account.isDemo) return null
        val database = databases.get(account.id)
        val stored = database.mediaProbeDao().probes(listOf(item.fileId)).firstOrNull { it.etag == item.etag }
            ?: database.mediaDao().get(item.fileId)
                ?.let { entity -> read(account, entity)?.also { store(account, listOf(it)) } }
        val offset = stored?.motionOffset
        val length = stored?.motionLength
        return if (offset != null && length != null) MotionVideo(offset, length) else null
    }

    /** The duration the player found, for videos whose header could not be read (WebM, MKV) (iOS §5.5.3). */
    suspend fun recordDuration(account: Account, item: MediaItem, durationMs: Long) {
        if (item.kind != MediaKind.VIDEO || durationMs <= 0) return
        val stored = databases.get(account.id).mediaProbeDao().probes(listOf(item.fileId))
            .firstOrNull { it.etag == item.etag }
        if (stored?.durationMs != null) return
        store(account, listOf(MediaProbeEntity(item.fileId, item.etag, durationMs, null, null)))
    }

    /** Files removed by a sync meanwhile fail the foreign key; their results are simply dropped. */
    private suspend fun store(account: Account, probes: List<MediaProbeEntity>) {
        try {
            databases.get(account.id).mediaProbeDao().upsert(probes)
        } catch (e: android.database.SQLException) {
            PhotosLog.d(TAG, "Could not store ${probes.size} header results", e)
        }
    }

    private suspend fun read(account: Account, entity: MediaEntity): MediaProbeEntity? = try {
        val source = sources(account, entity.toMediaItem())
        if (entity.kind == MediaKind.VIDEO.name) {
            MediaProbeEntity(entity.fileId, entity.etag, VideoDuration.read(source), null, null)
        } else {
            val video = MotionPhotos.find(source)
            MediaProbeEntity(entity.fileId, entity.etag, null, video?.offset, video?.length)
        }
    } catch (e: CancellationException) {
        attempted.remove(key(account.id, entity))
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        // Offline, a server error or a file that changed meanwhile: no badge, the next app start tries again.
        PhotosLog.d(TAG, "Could not read the header of ${entity.fileId}", e)
        null
    }

    private fun isProbed(entity: MediaEntity) =
        entity.kind == MediaKind.VIDEO.name || (canHoldMotion(entity.mimeType) && looksLikeMotionPhoto(entity.name))

    private fun key(account: AccountId, entity: MediaEntity) = "${account.value}/${entity.fileId}/${entity.etag}"

    companion object {
        private const val TAG = "MediaProbes"
        private const val MAX_PARALLEL = 3
        private val MOTION_NAMES = listOf(
            Regex("^MVIMG_.*", RegexOption.IGNORE_CASE),
            Regex(".*[._]MP\\.(jpe?g|heic|heif)$", RegexOption.IGNORE_CASE),
        )

        /** JPEG, and HEIC/HEIF (Motion Photo 1.0 keeps the video in an `mpvd` box there). */
        private val MOTION_MIME_TYPES = setOf("image/jpeg", "image/heic", "image/heif")

        private fun canHoldMotion(mimeType: String) = mimeType in MOTION_MIME_TYPES

        /**
         * Names cameras give motion photos (Pixel `PXL_…MP.jpg` or `.HEIC`, older `MVIMG_…`): the grid reads only
         * these. Others, for example Samsung's, are found when they are opened in the viewer.
         */
        fun looksLikeMotionPhoto(name: String): Boolean = MOTION_NAMES.any { it.matches(name) }
    }
}
