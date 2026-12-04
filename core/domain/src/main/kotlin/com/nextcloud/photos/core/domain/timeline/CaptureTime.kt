/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.timeline

import com.nextcloud.photos.core.model.TimelineEntry
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * When a shot was taken (epoch seconds) and the UTC offset of the place it was taken, in seconds; [offset] is null
 * when unknown, and the shot then counts in this device's time zone.
 */
data class Capture(val instant: Long, val offset: Int?)

/**
 * Capture times in the photo's own time zone (TL-2, as iOS §7.1 / photos-extended-api.md capture-local-time).
 *
 * The server's `original_date_time` comes from EXIF `DateTimeOriginal`, a wall-clock time without zone. Nextcloud 33
 * reads it as UTC; Photos 7 (Nextcloud 34) applies `OffsetTimeOriginal` when the camera wrote one. With the EXIF read
 * as well, [resolve] tells which of the two the server did and gives the real instant and the offset, whatever the
 * server version: days are then grouped by the date where the photo was taken (a trip to Tokyo shows Tokyo dates) and
 * the timeline stays ordered by instant within a day.
 */
object CaptureTime {
    private val EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    private const val SECONDS_PER_DAY = 86_400L

    /** EXIF `DateTimeOriginal` ("2024:06:14 23:30:00") as that wall-clock time in UTC (epoch seconds), or null. */
    fun parseLocal(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            LocalDateTime.parse(text, EXIF_DATE).toEpochSecond(ZoneOffset.UTC)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /**
     * The real capture time of a photo.
     *
     * @param serverTime `nc:metadata-photos-original_date_time`
     * @param localTime EXIF `DateTimeOriginal` read as UTC ([parseLocal]); null when the photo has none
     * @param offset EXIF `OffsetTimeOriginal` in seconds; null when the camera wrote none
     * @param zone this device's time zone, for a wall-clock time without offset
     */
    fun resolve(serverTime: Long, localTime: Long?, offset: Int?, zone: ZoneId): Capture = when {
        // The date did not come from the EXIF; the server's time is all there is.
        localTime == null -> Capture(serverTime, offset)

        // Photos 7 applied the offset.
        offset != null && serverTime == localTime - offset -> Capture(serverTime, offset)

        // Nextcloud 33 (or no offset applied): the wall-clock time was read as UTC.
        offset != null && serverTime == localTime -> Capture(localTime - offset, offset)

        // A wall-clock time without zone: the camera's clock is taken to be in this device's zone (as the server
        // would have, had it known the zone), so the day is the one the camera wrote.
        offset == null && serverTime == localTime ->
            Capture(LocalDateTime.ofEpochSecond(localTime, 0, ZoneOffset.UTC).atZone(zone).toEpochSecond(), null)

        // The date was changed on the server after the photo was taken: the server wins.
        else -> Capture(serverTime, null)
    }

    /** The calendar date of the shot where it was taken, else in [zone]. */
    fun localDate(entry: TimelineEntry, zone: ZoneId): LocalDate =
        localDate(entry.captureTime, entry.captureOffset, zone)

    fun localDate(instant: Long, offset: Int?, zone: ZoneId): LocalDate = if (offset != null) {
        LocalDate.ofEpochDay(Math.floorDiv(instant + offset, SECONDS_PER_DAY))
    } else {
        Instant.ofEpochSecond(instant).atZone(zone).toLocalDate()
    }

    /** Date and time of the shot where it was taken, else in [zone]. */
    fun zoned(entry: TimelineEntry, zone: ZoneId): ZonedDateTime =
        Instant.ofEpochSecond(entry.captureTime).atZone(entry.captureOffset?.let(ZoneOffset::ofTotalSeconds) ?: zone)

    /**
     * Timeline order: newest local day first ([localDate]), within a day newest instant first, then the higher file id.
     * Without offsets that is plain instant order. [entries] already in order are returned as they are.
     */
    fun inTimelineOrder(entries: List<TimelineEntry>, zone: ZoneId): List<TimelineEntry> {
        if (entries.none { it.captureOffset != null }) {
            val order = compareByDescending<TimelineEntry> { it.captureTime }.thenByDescending { it.fileId }
            return if (isSorted(entries.size) { a, b -> order.compare(entries[a], entries[b]) }) {
                entries
            } else {
                entries.sortedWith(order)
            }
        }
        val days = LongArray(entries.size) { localDate(entries[it], zone).toEpochDay() }
        val order = compareByDescending<Int> { days[it] }
            .thenByDescending { entries[it].captureTime }
            .thenByDescending { entries[it].fileId }
        return if (isSorted(entries.size, order::compare)) {
            entries
        } else {
            entries.indices.sortedWith(order).map {
                entries[it]
            }
        }
    }

    private inline fun isSorted(size: Int, compare: (Int, Int) -> Int): Boolean {
        for (i in 1 until size) if (compare(i - 1, i) > 0) return false
        return true
    }
}
