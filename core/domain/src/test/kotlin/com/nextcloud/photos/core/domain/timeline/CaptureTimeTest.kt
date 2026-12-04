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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class CaptureTimeTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = 9 * HOUR

    private fun utc(text: String) = LocalDateTime.parse(text).toEpochSecond(ZoneOffset.UTC)

    private fun at(text: String) = OffsetDateTime.parse(text).toEpochSecond()

    private fun entry(id: Long, time: Long, offset: Int? = null) = TimelineEntry(
        fileId = id,
        captureTime = time,
        kind = MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        captureOffset = offset,
    )

    @Test
    fun parsesExifDates() {
        assertEquals(utc("2024-06-14T23:30:00"), CaptureTime.parseLocal("2024:06:14 23:30:00"))
        assertNull(CaptureTime.parseLocal("0000:00:00 00:00:00"))
        assertNull(CaptureTime.parseLocal("    :  :     :  :  "))
        assertNull(CaptureTime.parseLocal(null))
    }

    /** Nextcloud 33 reads the wall-clock time as UTC; the offset gives the real instant back. */
    @Test
    fun wallClockReadAsUtcIsCorrected() {
        val local = utc("2024-06-14T23:30:00")
        val capture = CaptureTime.resolve(serverTime = local, localTime = local, offset = tokyo, zone = berlin)
        assertEquals(Capture(at("2024-06-14T23:30:00+09:00"), tokyo), capture)
        assertEquals(LocalDate.of(2024, 6, 14), CaptureTime.localDate(capture.instant, capture.offset, berlin))
    }

    /** Photos 7 (Nextcloud 34) applies the offset itself. */
    @Test
    fun offsetAppliedByTheServerIsKept() {
        val local = utc("2024-06-14T23:30:00")
        val server = at("2024-06-14T23:30:00+09:00")
        assertEquals(Capture(server, tokyo), CaptureTime.resolve(server, local, tokyo, berlin))
    }

    /** Without an offset the camera's clock counts in the device's zone, so the day is the one the camera wrote. */
    @Test
    fun missingOffsetUsesTheDeviceZone() {
        val local = utc("2024-06-14T23:30:00")
        val capture = CaptureTime.resolve(local, local, null, berlin)
        assertEquals(Capture(at("2024-06-14T23:30:00+02:00"), null), capture)
        assertEquals(LocalDate.of(2024, 6, 14), CaptureTime.localDate(capture.instant, null, berlin))
    }

    @Test
    fun withoutExifDateTheServerTimeIsKept() {
        assertEquals(Capture(1_000, null), CaptureTime.resolve(1_000, null, null, berlin))
        // An info pane with only the offset still shows it.
        assertEquals(Capture(1_000, tokyo), CaptureTime.resolve(1_000, null, tokyo, berlin))
        // A date changed on the server after the shot: the server wins, the camera's offset no longer applies.
        assertEquals(Capture(1_000, null), CaptureTime.resolve(1_000, utc("2024-06-14T23:30:00"), tokyo, berlin))
    }

    /** 02:30 on the night clocks go forward does not exist in Berlin; it becomes 03:30, still that day. */
    @Test
    fun wallClockInTheDstGap() {
        val local = utc("2026-03-29T02:30:00")
        val capture = CaptureTime.resolve(local, local, null, berlin)
        assertEquals(at("2026-03-29T03:30:00+02:00"), capture.instant)
        assertEquals(LocalDate.of(2026, 3, 29), CaptureTime.localDate(capture.instant, null, berlin))
    }

    /** 02:30 on the night clocks go back happens twice; the earlier one is taken. */
    @Test
    fun wallClockInTheDstOverlap() {
        val local = utc("2026-10-25T02:30:00")
        assertEquals(at("2026-10-25T02:30:00+02:00"), CaptureTime.resolve(local, local, null, berlin).instant)
    }

    @Test
    fun localDatesAcrossZones() {
        val instant = at("2024-06-14T16:00:00Z")
        // 01:00 on the 15th in Tokyo, 18:00 on the 14th in Berlin, 06:00 on the 14th in Honolulu.
        assertEquals(LocalDate.of(2024, 6, 15), CaptureTime.localDate(entry(1, instant, tokyo), berlin))
        assertEquals(LocalDate.of(2024, 6, 14), CaptureTime.localDate(entry(1, instant), berlin))
        assertEquals(LocalDate.of(2024, 6, 14), CaptureTime.localDate(entry(1, instant, -10 * HOUR), berlin))
        assertEquals("2024-06-15T01:00+09:00", CaptureTime.zoned(entry(1, instant, tokyo), berlin).toString())
        // Before 1970
        assertEquals(LocalDate.of(1969, 12, 31), CaptureTime.localDate(entry(1, -1, 0), berlin))
    }

    /** Within a day by instant; the days by the date where they were taken. */
    @Test
    fun orderIsByLocalDayThenInstant() {
        val tokyoMorning = entry(1, at("2024-06-15T01:00:00+09:00"), tokyo) // 14th 16:00 UTC, Tokyo's 15th
        val berlinEvening = entry(2, at("2024-06-14T20:00:00+02:00")) // 14th 18:00 UTC
        val berlinNoon = entry(3, at("2024-06-14T12:00:00+02:00"))
        val ordered = CaptureTime.inTimelineOrder(listOf(berlinEvening, tokyoMorning, berlinNoon), berlin)
        assertEquals(listOf(1L, 2L, 3L), ordered.map { it.fileId })
    }

    @Test
    fun orderedEntriesAreReturnedAsTheyAre() {
        val plain = listOf(entry(2, 2_000), entry(1, 1_000))
        assertSame(plain, CaptureTime.inTimelineOrder(plain, berlin))
        val withOffsets = listOf(entry(2, 200_000, tokyo), entry(1, 1_000))
        assertSame(withOffsets, CaptureTime.inTimelineOrder(withOffsets, berlin))
        // Instants corrected after the database's order: sorted again.
        assertEquals(listOf(2L, 1L), CaptureTime.inTimelineOrder(plain.reversed(), berlin).map { it.fileId })
    }

    private companion object {
        const val HOUR = 3600
    }
}
