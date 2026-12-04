/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.timeline

import com.nextcloud.photos.core.model.TimelineEntry
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** How finely the grid groups (zoom levels, SPEC §6.4: years → months → days → all photos). */
enum class Grouping { YEAR, MONTH, DAY }

/** A header plus its items, newest first. */
data class TimelineSection(
    val key: String,
    val year: Int,
    val month: Int?,
    val day: LocalDate?,
    val items: List<TimelineEntry>,
)

private const val GRID_ITEM_HASH_FACTOR = 31

/** One row of the flattened grid: a section header or a photo (the RecyclerView's item list). */
sealed interface GridItem {
    val stableId: Long

    /*
     * Equality looks at the section's key and size, not at all its entries: comparing two timelines (the UI state does
     * that on the main thread) would otherwise compare every day once per photo in it, which takes seconds for days
     * with hundreds of photos.
     */

    class Header(val section: TimelineSection, val headerIndex: Int) : GridItem {
        // Negative ids for headers so they never collide with file ids.
        override val stableId: Long = -1L - headerIndex

        override fun equals(other: Any?): Boolean = other is Header && other.headerIndex == headerIndex &&
            other.section.key == section.key && other.section.items.size == section.items.size

        override fun hashCode(): Int = section.key.hashCode() * GRID_ITEM_HASH_FACTOR + headerIndex

        override fun toString(): String = "Header(${section.key}, $headerIndex)"
    }

    class Photo(val entry: TimelineEntry, val section: TimelineSection) : GridItem {
        override val stableId: Long = entry.fileId

        override fun equals(other: Any?): Boolean =
            other is Photo && other.entry == entry && other.section.key == section.key

        override fun hashCode(): Int = entry.hashCode() * GRID_ITEM_HASH_FACTOR + section.key.hashCode()

        override fun toString(): String = "Photo(${entry.fileId}, ${section.key})"
    }
}

/**
 * Groups the timeline into sections by calendar day, month or year (TL-2): the date where the photo was taken when its
 * offset is known, else in [zone]. The entries come in [CaptureTime.inTimelineOrder].
 */
object TimelineSections {

    fun group(entries: List<TimelineEntry>, grouping: Grouping, zone: ZoneId): List<TimelineSection> {
        if (entries.isEmpty()) return emptyList()
        val sections = mutableListOf<TimelineSection>()
        var currentKey: String? = null
        var current = mutableListOf<TimelineEntry>()
        var currentDate: LocalDate? = null
        fun flush() {
            val date = currentDate ?: return
            sections += TimelineSection(
                key = currentKey!!,
                year = date.year,
                month = if (grouping == Grouping.YEAR) null else date.monthValue,
                day = if (grouping == Grouping.DAY) date else null,
                items = current,
            )
        }
        for (entry in entries) {
            val date = CaptureTime.localDate(entry, zone)
            val key = when (grouping) {
                Grouping.YEAR -> date.year.toString()
                Grouping.MONTH -> YearMonth.from(date).toString()
                Grouping.DAY -> date.toString()
            }
            if (key != currentKey) {
                flush()
                currentKey = key
                currentDate = date
                current = mutableListOf()
            }
            current += entry
        }
        flush()
        return sections
    }

    /** Headers and photos in grid order. */
    fun flatten(sections: List<TimelineSection>): List<GridItem> {
        val items = ArrayList<GridItem>(sections.sumOf { it.items.size } + sections.size)
        sections.forEachIndexed { index, section ->
            items += GridItem.Header(section, index)
            section.items.forEach { items += GridItem.Photo(it, section) }
        }
        return items
    }
}
