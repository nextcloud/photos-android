/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.database.library.CaptureCamera
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.domain.exif.ExifParser
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.FileExif
import com.nextcloud.photos.core.network.PhotoMetadataService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the capture time zones of the photos (TL-2): the server's timeline listing has no EXIF offset (its EXIF block
 * would make every page several times larger), so after each sync the EXIF of photos not read yet is asked for in
 * batches by file id, newest first, and stored per file version. Each photo is read once; the timeline then groups it
 * by the date where it was taken (as iOS keeps `captureOffset` lazily, photos-apple SPEC §5.4.2). The camera data of
 * Insights (camera, lens, focal length, aperture, ISO, exposure; SPEC §7.8, iOS `photoExif`) comes with the same
 * answer; rows read before Insights are read again once.
 */
@Singleton
class CaptureOffsets(
    private val databases: LibraryDatabases,
    private val read: suspend (Account, List<Long>) -> List<FileExif>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    @Inject
    constructor(databases: LibraryDatabases, credentials: AccountCredentialsProvider, service: PhotoMetadataService) :
        this(databases, { account, ids -> service.exifOfFiles(credentials.credentials(account), ids) })

    private val running = ConcurrentHashMap<AccountId, Mutex>()

    /** Runs [fill] in the background: a sync (and the next account's sync) does not wait for it. */
    fun start(account: Account) {
        scope.launch { fill(account) }
    }

    /**
     * Reads what is missing; a second call while one runs returns at once. Failures (offline, server errors) end the
     * run quietly: what was read is kept, the next sync goes on from there.
     */
    suspend fun fill(account: Account) {
        val lock = running.getOrPut(account.id) { Mutex() }
        if (!lock.tryLock()) return
        try {
            readMissing(account)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.d(TAG, "Capture offsets not read", e)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun readMissing(account: Account) {
        val dao = databases.get(account.id).mediaCaptureDao()
        val todo = dao.unread()
        if (todo.isEmpty()) return
        PhotosLog.d(TAG, "Reading the capture offsets of ${todo.size} photos")
        for (batch in todo.chunked(BATCH_SIZE)) {
            val answered = read(account, batch.map { it.fileId }).associateBy { it.fileId }
            // A file the server did not list (moved, deleted) is stored as "none" for this version: the next sync
            // drops or updates it.
            dao.store(
                batch.map { item ->
                    answered[item.fileId]?.toEntity()
                        ?: MediaCaptureEntity(item.fileId, item.etag, null, null, camera = null, facts = true)
                },
            )
        }
    }

    private fun FileExif.toEntity(): MediaCaptureEntity {
        val exif = ExifParser.parse(tags)
        val camera = CaptureCamera(
            camera = exif.camera,
            lens = exif.lens,
            focalLength = exif.focalLength,
            focalLength35 = exif.focalLength35?.toDouble(),
            aperture = exif.fNumber,
            iso = exif.iso,
            exposure = exif.exposureTime,
        )
        return MediaCaptureEntity(
            fileId = fileId,
            etag = etag,
            localTime = CaptureTime.parseLocal(tags[DATE_TIME_ORIGINAL]),
            captureOffset = ExifParser.parseOffset(tags[OFFSET_TIME_ORIGINAL]),
            camera = camera,
            facts = true,
        )
    }

    private companion object {
        const val TAG = "CaptureOffsets"
        const val BATCH_SIZE = 200
        const val DATE_TIME_ORIGINAL = "DateTimeOriginal"
        const val OFFSET_TIME_ORIGINAL = "OffsetTimeOriginal"
    }
}
