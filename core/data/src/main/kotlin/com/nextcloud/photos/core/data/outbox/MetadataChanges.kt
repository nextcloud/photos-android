/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.domain.organize.localTimeFor
import com.nextcloud.photos.core.domain.timeline.Capture
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MetadataEdit
import kotlinx.serialization.Serializable

/**
 * A photo's date and place as the index had them before a [OutboxOperation.SetMetadata], for a refused change:
 * the server's time, the EXIF capture read for the version [etag] ([hadCapture] false: none was read yet), and the
 * position with its place.
 */
@Serializable
data class MetadataBefore(
    val serverTime: Long,
    val etag: String,
    val hadCapture: Boolean,
    val localTime: Long?,
    val captureOffset: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    val placeCountry: String?,
) {
    companion object {
        fun of(item: MediaItem, capture: MediaCaptureEntity?) = MetadataBefore(
            serverTime = item.captureTime,
            etag = item.etag,
            hadCapture = capture != null,
            localTime = capture?.localTime,
            captureOffset = capture?.captureOffset,
            latitude = item.latitude,
            longitude = item.longitude,
            place = item.place,
            placeCountry = item.placeCountry,
        )
    }
}

/**
 * The local side of a date or place change (SPEC §7.16): the photo moves in the timeline and on the map at once,
 * wherever the index has a copy of it. A new position has no place name until the server names it (next sync).
 */
internal object MetadataChanges {
    /**
     * Applies [edit] to the index for the file version [etag]. [rewritten]: the edit was written into the file's EXIF
     * (servers without metadata editing), so the server reads the new wall-clock time from it at the next sync.
     */
    suspend fun apply(db: LibraryDatabase, edit: MetadataEdit, etag: String, rewritten: Boolean = false) {
        val dao = db.metadataDao()
        val serverTime = if (rewritten) edit.captureTime else edit.serverTime
        if (edit.changesDate && serverTime != null) {
            dao.setCaptureTime(edit.fileId, serverTime)
            val localTime = if (rewritten) {
                edit.localTime
            } else {
                localTimeFor(serverTime, Capture(edit.captureTime ?: serverTime, edit.captureOffset))
            }
            db.mediaCaptureDao().store(listOf(MediaCaptureEntity(edit.fileId, etag, localTime, edit.captureOffset)))
        }
        val latitude = edit.latitude
        val longitude = edit.longitude
        if (edit.removeLocation) {
            dao.setPosition(edit.fileId, null, null, null, null)
        } else if (latitude != null && longitude != null) {
            dao.setPosition(edit.fileId, latitude, longitude, null, null)
        }
    }

    /** Puts back what [apply] changed, after the server refused the change for good. */
    suspend fun revert(db: LibraryDatabase, fileId: Long, edit: MetadataEdit, before: MetadataBefore) {
        val dao = db.metadataDao()
        if (edit.changesDate) {
            dao.setCaptureTime(fileId, before.serverTime)
            val captures = db.mediaCaptureDao()
            if (before.hadCapture) {
                captures.store(listOf(MediaCaptureEntity(fileId, before.etag, before.localTime, before.captureOffset)))
            } else {
                captures.delete(fileId)
            }
        }
        if (edit.changesLocation) {
            dao.setPosition(fileId, before.latitude, before.longitude, before.place, before.placeCountry)
        }
    }
}
