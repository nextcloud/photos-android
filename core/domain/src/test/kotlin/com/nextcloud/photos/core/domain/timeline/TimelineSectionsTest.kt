/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.timeline

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TimelineSectionsTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun entry(id: Long, time: String, offset: Int? = null) = TimelineEntry(
        fileId = id,
        captureTime = ZonedDateTime.parse(time).toEpochSecond(),
        captureOffset = offset,
        kind = MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
    )

    private val entries = listOf(
        entry(4, "2026-03-02T00:30:00+01:00[Europe/Berlin]"),
        entry(3, "2026-03-01T23:30:00+01:00[Europe/Berlin]"),
        entry(2, "2026-02-14T12:00:00+01:00[Europe/Berlin]"),
        entry(1, "2025-12-31T23:59:00+01:00[Europe/Berlin]"),
    )

    @Test
    fun gridItemsCompareTheirSectionByKeyAndSize() {
        val day = TimelineSections.group(entries.take(2), Grouping.DAY, ZoneId.of("UTC")).single()
        val copy = day.copy(items = day.items.map { it.copy() })
        assertEquals(GridItem.Photo(entries[0], day), GridItem.Photo(entries[0], copy))
        assertEquals(GridItem.Header(day, 0), GridItem.Header(copy, 0))
        assertNotEquals(GridItem.Photo(entries[0], day), GridItem.Photo(entries[0].copy(favorite = true), day))
        assertNotEquals(GridItem.Header(day, 0), GridItem.Header(day.copy(items = day.items.take(1)), 0))
        assertNotEquals(GridItem.Photo(entries[0], day), GridItem.Photo(entries[0], day.copy(key = "2026-02-28")))
    }

    /** The UI state compares timelines on the main thread; one huge day must not make that quadratic. */
    @Test(timeout = LARGE_TIMELINE_TIMEOUT_MS)
    fun comparingTwoLargeTimelinesIsFast() {
        // New entries for each timeline, as from each database read.
        fun timeline() = TimelineSections.flatten(
            TimelineSections.group(
                (1L..LARGE_DAY).map { entry(it, "2026-03-01T12:00:00+01:00[Europe/Berlin]") },
                Grouping.DAY,
                berlin,
            ),
        )

        assertEquals(timeline(), timeline())
    }

    @Test
    fun groupsByLocalDay() {
        val days = TimelineSections.group(entries, Grouping.DAY, berlin)
        assertEquals(listOf("2026-03-02", "2026-03-01", "2026-02-14", "2025-12-31"), days.map { it.key })
        assertEquals(LocalDate.of(2026, 3, 1), days[1].day)
    }

    @Test
    fun theDayDependsOnTheTimeZone() {
        // 00:30 in Berlin is still 1 March in UTC.
        val days = TimelineSections.group(entries.take(2), Grouping.DAY, ZoneId.of("UTC"))
        assertEquals(listOf("2026-03-01"), days.map { it.key })
    }

    /** TL-2: a trip to Tokyo shows Tokyo dates, whatever the device's zone; photos without offset use the device's. */
    @Test
    fun photosWithOffsetGroupByTheDateWhereTheyWereTaken() {
        val tokyo = 9 * 3600
        val trip = listOf(
            // Taken 00:30 and 08:00 on 2 March in Tokyo: 1 March in Berlin
            entry(13, "2026-03-02T08:00:00+09:00[Asia/Tokyo]", tokyo),
            entry(12, "2026-03-02T00:30:00+09:00[Asia/Tokyo]", tokyo),
            entry(11, "2026-03-01T23:00:00+09:00[Asia/Tokyo]", tokyo),
            // From a phone without offsets, at home before the trip
            entry(10, "2026-02-27T12:00:00+01:00[Europe/Berlin]"),
        )
        for (zone in listOf(berlin, ZoneId.of("America/New_York"), ZoneId.of("Pacific/Kiritimati"))) {
            val days = TimelineSections.group(CaptureTime.inTimelineOrder(trip, zone), Grouping.DAY, zone)
            assertEquals(
                zone.id,
                listOf("2026-03-02" to listOf(13L, 12L), "2026-03-01" to listOf(11L)),
                days.take(2).map { day -> day.key to day.items.map { it.fileId } },
            )
        }
        assertEquals("2026-02-27", TimelineSections.group(trip, Grouping.DAY, berlin).last().key)
    }

    @Test
    fun groupsByMonthAndYear() {
        assertEquals(
            listOf("2026-03", "2026-02", "2025-12"),
            TimelineSections.group(entries, Grouping.MONTH, berlin).map {
                it.key
            },
        )
        assertEquals(listOf("2026", "2025"), TimelineSections.group(entries, Grouping.YEAR, berlin).map { it.key })
    }

    @Test
    fun flattenPutsHeadersBeforeTheirPhotosWithStableIds() {
        val grid = TimelineSections.flatten(TimelineSections.group(entries, Grouping.MONTH, berlin))
        assertEquals(listOf(-1L, 4L, 3L, -2L, 2L, -3L, 1L), grid.map { it.stableId })
    }

    private companion object {
        const val LARGE_DAY = 20_000L
        const val LARGE_TIMELINE_TIMEOUT_MS = 2_000L
    }
}
