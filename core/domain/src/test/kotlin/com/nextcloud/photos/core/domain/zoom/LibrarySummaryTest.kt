/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

/** Years, months and days with their key photos (as iOS `LibrarySummaryTests`). */
class LibrarySummaryTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun entry(
        id: Long,
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 12,
        favorite: Boolean = false,
        mime: String = "image/jpeg",
    ) = TimelineEntry(
        fileId = id,
        captureTime = ZonedDateTime.of(year, month, day, hour, 0, 0, 0, berlin).toEpochSecond(),
        kind = MediaKind.IMAGE,
        mimeType = mime,
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = favorite,
        isLivePhoto = false,
        blurHash = "LKO2?U%2Tw=w]~RBVZRi};RPxuwH",
    )

    @Test
    fun bucketsAndKeyPhotos() {
        val entries = listOf(
            entry(1, 2026, 11, 22, hour = 20),
            entry(2, 2026, 11, 22, hour = 10, favorite = true),
            entry(3, 2026, 11, 3),
            entry(4, 2026, 10, 31, mime = "image/png"),
            entry(5, 2026, 10, 30).copy(kind = MediaKind.VIDEO),
            entry(6, 2025, 1, 1).copy(hasPreview = false),
            entry(7, 2025, 1, 1, hour = 9, mime = "image/png"),
        )
        val summary = LibrarySummary(entries, berlin)
        assertEquals(listOf(2026, 2025), summary.years.map { it.id })
        assertEquals(listOf(202611, 202610, 202501), summary.months.map { it.id })
        assertEquals(listOf(20261122, 20261103, 20261031, 20261030, 20250101), summary.days.map { it.id })
        // The favourite stands for its year and month.
        assertEquals(2L, summary.years[0].key.fileId)
        assertEquals(2L, summary.months[0].key.fileId)
        // Both lose against a plain photo; the video (-0.3) loses less than the PNG (-0.4).
        assertEquals(5L, summary.months[1].key.fileId)
        // No preview loses even against a PNG.
        assertEquals(7L, summary.years[1].key.fileId)
        assertEquals(5, summary.years[0].count)
        assertEquals(LocalDate.of(2026, 11, 22), summary.years[0].date)
        // A day's highlights: the key photo first, then the rest in grid order.
        assertEquals(listOf(2L, 1L), summary.days[0].highlights.map { it.fileId })
        assertEquals(listOf(7L, 6L), summary.days[4].highlights.map { it.fileId })
        assertTrue(summary.years.all { it.highlights.isEmpty() })
        assertTrue(summary.months.all { it.highlights.isEmpty() })
        // Lookups between levels.
        assertEquals(20261103, summary.bucket(LibraryZoomLevel.DAYS, 2)?.id)
        assertEquals(1, summary.bucketIndex(LibraryZoomLevel.MONTHS, summary.days[3].range.first))
        assertEquals(2025, summary.bucket(LibraryZoomLevel.YEARS, 5)?.id)
        assertNull(summary.bucket(LibraryZoomLevel.YEARS, 99))
        assertEquals(3, summary.indexOf(4))
        assertNull(summary.indexOf(99))
        assertEquals(summary.days, summary.buckets(LibraryZoomLevel.ALL))
        assertTrue(LibrarySummary.EMPTY.years.isEmpty())
    }

    @Test
    fun localCalendarDecidesTheDay() {
        // 00:30 in Berlin is still the previous day in UTC.
        val entries = listOf(entry(1, 2026, 3, 2, hour = 0), entry(2, 2026, 3, 1, hour = 23))
        assertEquals(listOf(20260302, 20260301), LibrarySummary(entries, berlin).days.map { it.id })
        assertEquals(listOf(20260301), LibrarySummary(entries, ZoneId.of("UTC")).days.map { it.id })
    }

    @Test
    fun stackedCopiesFindTheirStack() {
        val entries = listOf(entry(1, 2026, 1, 1).copy(stackMembers = listOf(10, 11)), entry(2, 2026, 1, 1))
        assertEquals(0, LibrarySummary(entries, berlin).indexOf(11))
    }

    /** SPEC §13: 100 000 items, well under a second on a CI machine. */
    @Test
    fun hundredThousandItems() {
        val random = Random(seed = 11)
        val now = ZonedDateTime.of(2026, 12, 1, 12, 0, 0, 0, berlin).toEpochSecond()
        val span = 8L * 365 * 86_400
        val entries = (0 until 100_000).map { i ->
            entry(i + 1L, 2026, 1, 1, favorite = i % 50 == 0).copy(captureTime = now - random.nextLong(span))
        }.sortedByDescending { it.captureTime }
        var summary = LibrarySummary.EMPTY
        val millis = (0 until 3).minOf {
            val start = System.nanoTime()
            summary = LibrarySummary(entries, berlin)
            (System.nanoTime() - start) / 1_000_000
        }
        println("LibrarySummary 100k: $millis ms, ${summary.years.size} years, ${summary.days.size} days")
        assertTrue(summary.days.size > 2900)
        assertEquals(100_000, summary.days.sumOf { it.count })
        assertEquals(100_000, summary.years.sumOf { it.count })
        assertTrue("took $millis ms", millis < 1_000)
    }
}
