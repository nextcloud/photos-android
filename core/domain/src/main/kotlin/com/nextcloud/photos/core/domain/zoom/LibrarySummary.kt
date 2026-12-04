/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import java.time.LocalDate
import java.time.ZoneId

/** A year, month or day of the Library's zoom levels with the photos that stand for it. */
data class SummaryBucket(
    /** `YYYY`, `YYYYMM` or `YYYYMMDD` in the local calendar. */
    val id: Int,
    /** The newest day in the bucket. */
    val date: LocalDate,
    /** Range into [LibrarySummary.entries]. */
    val range: IntRange,
    /** The photo shown for it. */
    val key: TimelineEntry,
    /** A few of its best photos in grid order, the key photo first (days only; empty for years and months). */
    val highlights: List<TimelineEntry> = emptyList(),
) {
    val count: Int get() = range.last - range.first + 1
    val year: Int get() = date.year
}

/**
 * The years, months and days of the timeline with their key photos (SPEC §6.4, as iOS §15.5 `LibrarySummary`).
 *
 * Built off the main thread from the same entries the grid shows (newest first): one pass that groups them by
 * local calendar day (one calendar lookup per day), one that scores every entry ([KeyPhoto]), and one per level
 * that picks the best of each range.
 */
class LibrarySummary(val entries: List<TimelineEntry>, zone: ZoneId) {
    val years: List<SummaryBucket>
    val months: List<SummaryBucket>
    val days: List<SummaryBucket>

    init {
        val scores = FloatArray(entries.size) { KeyPhoto.score(entries[it]) }
        val dayRanges = groupByDay(entries, zone)
        days = dayRanges.mapNotNull { (date, range) ->
            bucket(date.dayId(), date, range, scores, DAY_HIGHLIGHTS)
        }
        months = merge(dayRanges) { it.monthId() }.mapNotNull { (date, range) ->
            bucket(date.monthId(), date, range, scores, 1)
        }
        years = merge(dayRanges) { it.year }.mapNotNull { (date, range) ->
            bucket(date.year, date, range, scores, 1)
        }
    }

    fun buckets(level: LibraryZoomLevel): List<SummaryBucket> = when (level) {
        LibraryZoomLevel.YEARS -> years
        LibraryZoomLevel.MONTHS -> months
        LibraryZoomLevel.DAYS, LibraryZoomLevel.ALL -> days
    }

    /** Position in [buckets] of the bucket of [level] that holds the entry at [index]; null when there is none. */
    fun bucketIndex(level: LibraryZoomLevel, index: Int): Int? {
        val list = buckets(level)
        var low = 0
        var high = list.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val range = list[mid].range
            when {
                index in range -> return mid
                range.first > index -> high = mid - 1
                else -> low = mid + 1
            }
        }
        return null
    }

    fun bucket(level: LibraryZoomLevel, index: Int): SummaryBucket? =
        bucketIndex(level, index)?.let { buckets(level)[it] }

    /** The index in [entries] of a file; stacked copies count as their stack. */
    fun indexOf(fileId: Long): Int? =
        entries.indexOfFirst { it.fileId == fileId || fileId in it.stackMembers }.takeIf { it >= 0 }

    private fun bucket(id: Int, date: LocalDate, range: IntRange, scores: FloatArray, highlights: Int): SummaryBucket? {
        val picked = if (highlights > 1) KeyPhoto.highlights(range, scores, highlights) else emptyList()
        val key = picked.firstOrNull() ?: KeyPhoto.best(range, scores) ?: return null
        return SummaryBucket(id, date, range, entries[key], picked.map { entries[it] })
    }

    companion object {
        /** How many photos a day shows at most: its mosaic (one large, two small). */
        const val DAY_HIGHLIGHTS = 3

        private const val MONTH_ID_FACTOR = 100

        val EMPTY = LibrarySummary(emptyList(), ZoneId.of("UTC"))

        private fun LocalDate.monthId() = year * MONTH_ID_FACTOR + monthValue

        private fun LocalDate.dayId() = monthId() * MONTH_ID_FACTOR + dayOfMonth

        /** Consecutive day ranges, newest first; the calendar is asked once per day, not once per entry. */
        private fun groupByDay(entries: List<TimelineEntry>, zone: ZoneId): List<Pair<LocalDate, IntRange>> {
            val result = mutableListOf<Pair<LocalDate, IntRange>>()
            var date: LocalDate? = null
            var start = 0
            var dayStart = Long.MAX_VALUE
            var dayEnd = Long.MIN_VALUE
            entries.forEachIndexed { index, entry ->
                val time = entry.captureTime
                val inZone = entry.captureOffset == null
                if (inZone && time >= dayStart && time < dayEnd) return@forEachIndexed
                // TL-2: the date where the photo was taken when its offset is known.
                val day = CaptureTime.localDate(entry, zone)
                dayStart = if (inZone) day.atStartOfDay(zone).toEpochSecond() else Long.MAX_VALUE
                dayEnd = if (inZone) day.plusDays(1).atStartOfDay(zone).toEpochSecond() else Long.MIN_VALUE
                if (day == date) return@forEachIndexed
                date?.let { result += it to (start until index) }
                date = day
                start = index
            }
            date?.let { result += it to (start until entries.size) }
            return result
        }

        /** Joins consecutive days with the same [key] (month or year). */
        private fun merge(
            days: List<Pair<LocalDate, IntRange>>,
            key: (LocalDate) -> Int,
        ): List<Pair<LocalDate, IntRange>> {
            val result = mutableListOf<Pair<LocalDate, IntRange>>()
            for ((date, range) in days) {
                val last = result.lastOrNull()
                if (last != null && key(last.first) == key(date)) {
                    result[result.lastIndex] = last.first to (last.second.first..range.last)
                } else {
                    result += date to range
                }
            }
            return result
        }
    }
}
