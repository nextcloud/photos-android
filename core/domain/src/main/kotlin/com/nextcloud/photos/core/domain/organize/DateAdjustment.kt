/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import com.nextcloud.photos.core.domain.timeline.Capture
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MetadataEdit
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * When a photo was taken, as the index knows it: the server's `original_date_time` ([serverTime]) and what the app
 * read from the EXIF for the current version ([localTime], [offset]; TL-2). [capture] is what the app shows.
 */
data class PhotoCapture(val fileId: Long, val serverTime: Long, val localTime: Long?, val offset: Int?) {
    fun capture(zone: ZoneId): Capture = CaptureTime.resolve(serverTime, localTime, offset, zone)

    /** The wall-clock time the photo shows (in its own offset, else in [zone]) read as UTC, epoch seconds. */
    fun wallClock(zone: ZoneId): Long {
        val capture = capture(zone)
        return capture.instant + (capture.offset ?: offsetAt(zone, capture.instant))
    }
}

/**
 * Moves capture times (SPEC §7.16, as iOS `DateAdjustment`, §16.4.2): a [shift] for a camera clock that was wrong
 * (the intervals between the photos stay), and a [zone] for one that was right but in another zone than recorded:
 * the wall-clock time the photo shows stays, read in [zone] (its offset on that day, so summer time is right).
 */
data class DateAdjustment(val shift: Long = 0, val zone: ZoneId? = null) {
    val isEmpty: Boolean get() = shift == 0L && zone == null

    /** The edit for one photo, or null when nothing changes. [device] is this device's zone. */
    fun edit(photo: PhotoCapture, device: ZoneId): MetadataEdit? {
        if (isEmpty) return null
        val capture = photo.capture(device)
        val newCapture: Capture
        val serverTime: Long
        if (zone == null) {
            // Only the clock: the server's time moves by as much as the shown one, in whatever way it stores it.
            newCapture = Capture(capture.instant + shift, capture.offset)
            serverTime = photo.serverTime + shift
        } else {
            val wall = LocalDateTime.ofEpochSecond(photo.wallClock(device), 0, ZoneOffset.UTC)
            val instant = wall.atZone(zone).toEpochSecond() + shift
            newCapture = Capture(instant, offsetAt(zone, instant))
            serverTime = instant
        }
        val wall = newCapture.instant + (newCapture.offset ?: offsetAt(device, newCapture.instant))
        return MetadataEdit(
            fileId = photo.fileId,
            serverTime = serverTime,
            captureTime = newCapture.instant,
            captureOffset = newCapture.offset,
            localTime = wall,
        )
    }

    companion object {
        /**
         * "Set the first photo to": the shift that makes [first] (after a change of [zone]) show the wall-clock time
         * [target]; the others follow, so the intervals stay.
         */
        fun settingFirst(
            first: PhotoCapture,
            target: LocalDateTime,
            device: ZoneId,
            zone: ZoneId? = null,
        ): DateAdjustment {
            val zoned = DateAdjustment(zone = zone).edit(first, device)
            val shown = zoned?.localTime ?: first.wallClock(device)
            return DateAdjustment(target.toEpochSecond(ZoneOffset.UTC) - shown, zone)
        }
    }
}

/** The edit that puts back what an edit changes on a photo (iOS `MetadataEdit.inverse(of:)`). */
object MetadataUndo {
    fun inverse(edit: MetadataEdit, item: MediaItem, photo: PhotoCapture?, device: ZoneId): MetadataEdit {
        var undo = MetadataEdit(edit.fileId)
        if (edit.changesDate) {
            val before = photo ?: PhotoCapture(item.fileId, item.captureTime, null, null)
            val capture = before.capture(device)
            undo = undo.copy(
                serverTime = before.serverTime,
                captureTime = capture.instant,
                captureOffset = capture.offset,
                localTime = before.wallClock(device),
            )
        }
        if (edit.changesLocation) {
            val latitude = item.latitude
            val longitude = item.longitude
            undo = if (latitude != null && longitude != null) {
                undo.copy(latitude = latitude, longitude = longitude)
            } else {
                undo.copy(removeLocation = true)
            }
        }
        return undo
    }
}

/**
 * What the index keeps as the EXIF capture of a photo whose server time is [serverTime] so that
 * [CaptureTime.resolve] gives [capture] again: the wall-clock time for a known offset, the server's own time when it
 * holds a wall-clock time without zone, or nothing when it holds the instant.
 */
fun localTimeFor(serverTime: Long, capture: Capture): Long? = when {
    capture.offset != null -> capture.instant + capture.offset
    serverTime == capture.instant -> null
    else -> serverTime
}

private fun offsetAt(zone: ZoneId, instant: Long): Int =
    zone.rules.getOffset(Instant.ofEpochSecond(instant)).totalSeconds
