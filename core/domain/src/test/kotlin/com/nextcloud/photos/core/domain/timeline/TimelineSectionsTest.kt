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
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TimelineSectionsTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun entry(id: Long, time: String) = TimelineEntry(
        fileId = id,
        captureTime = ZonedDateTime.parse(time).toEpochSecond(),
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
}
