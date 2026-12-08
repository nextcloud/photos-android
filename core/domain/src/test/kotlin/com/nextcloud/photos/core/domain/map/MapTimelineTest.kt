/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/** The map's time range slider (MP-1). */
class MapTimelineTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(y: Int, m: Int, d: Int, h: Int = 12): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(berlin).toEpochSecond()

    @Test
    fun monthsFromTheOldestToTheNewestPhoto() {
        val timeline = MapTimeline.of(at(2021, 3, 15), at(2023, 6, 2), berlin)!!

        assertEquals(YearMonth.of(2021, 3), timeline.start)
        assertEquals(28, timeline.months)
        assertEquals(YearMonth.of(2023, 6), timeline.month(27))
    }

    @Test
    fun oneMonthWhenAllPhotosAreOfTheSameMonth() {
        val timeline = MapTimeline.of(at(2024, 5, 1), at(2024, 5, 31, 23), berlin)!!

        assertEquals(1, timeline.months)
        assertTrue(timeline.isAll(0, 0))
    }

    @Test
    fun noTimelineWithoutPhotos() {
        assertNull(MapTimeline.of(null, null, berlin))
        assertNull(MapTimeline.of(at(2024, 5, 1), at(2023, 5, 1), berlin))
    }

    @Test
    fun periodCoversWholeMonthsInTheZone() {
        val timeline = MapTimeline.of(at(2021, 3, 15), at(2023, 6, 2), berlin)!!

        // April to May 2021, in either order of the thumbs.
        val period = timeline.period(2, 1)
        assertEquals(LocalDateTime.of(2021, 4, 1, 0, 0).atZone(berlin).toEpochSecond(), period.first)
        assertEquals(LocalDateTime.of(2021, 6, 1, 0, 0).atZone(berlin).toEpochSecond(), period.last + 1)
        assertTrue(at(2021, 5, 31, 23) in period)
        assertFalse(at(2021, 6, 1, 0) in period)
        assertFalse(at(2021, 3, 31, 23) in period)
    }

    @Test
    fun rangeIsClampedToTheSlider() {
        val timeline = MapTimeline.of(at(2021, 3, 15), at(2021, 8, 2), berlin)!!

        assertEquals(0..5, timeline.clamp(-3, 40))
        assertTrue(timeline.isAll(0, 5))
        assertFalse(timeline.isAll(1, 5))
    }
}
