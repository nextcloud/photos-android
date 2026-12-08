/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

import com.nextcloud.photos.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The memory rules (ME-1…ME-3), with the cases of photos-apple `MemoriesTests` and time zones. */
class MemoriesTest {
    private val utc = ZoneId.of("UTC")

    private fun at(y: Int, m: Int, d: Int, h: Int = 12, zone: ZoneId = utc): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toEpochSecond()

    private fun photo(id: Long, instant: Long, place: String? = null, favorite: Boolean = false, offset: Int? = null) =
        MemoryCandidate(id, instant, offset, favorite, place)

    @Test
    fun onThisDayGroupsByYearsAgo() {
        val today = LocalDate.of(2026, 11, 22)
        val items = listOf(
            photo(1, at(2025, 11, 21)),
            photo(2, at(2025, 11, 25), favorite = true),
            photo(3, at(2020, 11, 19)),
            photo(4, at(2025, 11, 30)),
        )
        val memories = Memories.onThisDay(items, today, utc)
        assertEquals(listOf(MemoryKind.YearsAgo(1), MemoryKind.YearsAgo(6)), memories.map { it.kind })
        assertEquals(listOf(1L, 2L), memories[0].items)
        assertEquals(2L, memories[0].cover) // the favourite
        assertEquals("years-1", memories[0].id)
        assertEquals(LocalDate.of(2025, 11, 21), memories[0].firstDay)
        assertEquals(LocalDate.of(2025, 11, 25), memories[0].lastDay)
    }

    @Test
    fun onThisDayCoverIsTheMiddlePhotoWithoutFavourites() {
        val today = LocalDate.of(2026, 6, 10)
        val items = (1..5).map { photo(it.toLong(), at(2024, 6, 8 + it / 2, 8 + it)) }
        assertEquals(3L, Memories.onThisDay(items, today, utc).single().cover)
    }

    @Test
    fun onThisDayReachesTwentyYearsBackAndThreeDaysAround() {
        val today = LocalDate.of(2026, 12, 7)
        val items = listOf(
            photo(1, at(2006, 12, 4)), // 20 years, 3 days before: in
            photo(2, at(2005, 12, 7)), // 21 years: out
            photo(3, at(2025, 12, 10)), // 3 days after: in
            photo(4, at(2025, 12, 11)), // 4 days after: out
            photo(5, at(2026, 12, 6)), // this year: out
        )
        val memories = Memories.onThisDay(items, today, utc)
        assertEquals(listOf(MemoryKind.YearsAgo(1), MemoryKind.YearsAgo(20)), memories.map { it.kind })
        assertEquals(listOf(3L), memories[0].items)
        assertEquals(listOf(1L), memories[1].items)
    }

    @Test
    fun onThisDayAcrossTheTurnOfTheYear() {
        val today = LocalDate.of(2027, 1, 2)
        val items = listOf(photo(1, at(2025, 12, 30)), photo(2, at(2026, 1, 5)), photo(3, at(2026, 1, 6)))
        val memories = Memories.onThisDay(items, today, utc)
        assertEquals(listOf(1L, 2L), memories.single().items)
        assertEquals(MemoryKind.YearsAgo(1), memories.single().kind)
    }

    @Test
    fun leapDayFallsBackToTheTwentyEighth() {
        val today = LocalDate.of(2028, 2, 29)
        val windows = Memories.onThisDayWindows(today)
        assertEquals(LocalDate.of(2027, 2, 25), windows[0].first)
        assertEquals(LocalDate.of(2027, 3, 3), windows[0].last)
        assertEquals(LocalDate.of(2024, 2, 26), windows[3].first) // 2024 has 29 February
        assertEquals(4, Memories.yearsAgo(LocalDate.of(2024, 3, 3), today))
        assertNull(Memories.yearsAgo(LocalDate.of(2024, 3, 4), today))
    }

    @Test
    fun aPhotoCountsOnTheDayWhereItWasTaken() {
        val today = LocalDate.of(2026, 12, 7)
        val tokyo = ZoneOffset.ofHours(9)
        val berlin = ZoneId.of("Europe/Berlin")
        // Taken at 01:00 on 1 December 2025 in Tokyo: 30 November in Berlin, where the device is.
        val taken = LocalDateTime.of(2025, 12, 1, 1, 0).atOffset(tokyo).toEpochSecond()
        // On 7 December "on this day" reaches back to 4 December: neither day is in.
        assertTrue(Memories.onThisDay(listOf(photo(1, taken, offset = tokyo.totalSeconds)), today, berlin).isEmpty())
        // On 4 December it reaches 1 December: the photo counts by its Tokyo date…
        val fourth = LocalDate.of(2026, 12, 4)
        val withOffset = Memories.onThisDay(listOf(photo(1, taken, offset = tokyo.totalSeconds)), fourth, berlin)
        assertEquals(LocalDate.of(2025, 12, 1), withOffset.single().firstDay)
        // …and without an offset by Berlin's date, 30 November, which is out.
        assertTrue(Memories.onThisDay(listOf(photo(1, taken)), fourth, berlin).isEmpty())
    }

    @Test
    fun theDeviceZoneDecidesForPhotosWithoutOffset() {
        val instant = LocalDateTime.of(2025, 12, 10, 23, 30).atZone(utc).toEpochSecond()
        val today = LocalDate.of(2026, 12, 14)
        // 23:30 UTC on 10 December is 11 December in Berlin: in Berlin it is on this day of the 14th, in UTC not.
        assertTrue(Memories.onThisDay(listOf(photo(1, instant)), today, utc).isEmpty())
        assertEquals(1, Memories.onThisDay(listOf(photo(1, instant)), today, ZoneId.of("Europe/Berlin")).size)
    }

    @Test
    fun tripsNeedEightPhotosWithoutTwoDayGaps() {
        val items = (0 until 8).map {
            photo(it.toLong(), at(2026, 6, 1 + it / 4, 10 + it), place = if (it < 5) "Lisbon" else "Porto")
        } + photo(100, at(2026, 6, 10)) // a gap of more than two days: its own cluster, too small
        val trips = Memories.trips(items, utc)
        assertEquals(1, trips.size)
        assertEquals(MemoryKind.Trip(listOf("Lisbon", "Porto")), trips[0].kind)
        assertEquals(8, trips[0].items.size)
    }

    @Test
    fun tripsAreNewestFirstAndCoveredByTheMiddlePhoto() {
        val first = (0 until 8).map { photo(it.toLong(), at(2025, 3, 1, 8 + it)) }
        val second = (0 until 9).map { photo(10L + it, at(2026, 3, 1, 8 + it)) }
        val trips = Memories.trips(first + second, utc)
        assertEquals(listOf("trip-${at(2026, 3, 1, 8)}", "trip-${at(2025, 3, 1, 8)}"), trips.map { it.id })
        assertEquals(14L, trips[0].cover) // 08:00…16:00, middle 12:00
        assertEquals(MemoryKind.Trip(emptyList()), trips[0].kind)
    }

    @Test
    fun aGapOfExactlyTwoDaysKeepsTheTrip() {
        val items = (0 until 8).map { photo(it.toLong(), at(2026, 5, 1) + it * Memories.TRIP_GAP_SECONDS) }
        assertEquals(1, Memories.trips(items, utc).size)
    }

    @Test
    fun tripPlaces() {
        fun places(vararg names: String?) =
            Memories.tripPlaces(names.mapIndexed { i, name -> photo(i.toLong(), 0, place = name) })
        assertEquals(listOf("Lisbon"), places("Lisbon", "Lisbon", "Lisbon", "Porto"))
        assertEquals(listOf("Lisbon", "Porto"), places("Lisbon", "Lisbon", "Porto"))
        assertEquals(listOf("Lisbon", "Porto"), places("Porto", "Lisbon", null, ""))
        assertEquals(emptyList<String>(), places(null, " "))
    }

    @Test
    fun recapPicksTheNewestYearWithThirtyPhotos() {
        val items = (0 until 40).map {
            photo(it.toLong(), at(2025, 1 + it % 12, 1 + it % 28), favorite = it == 5)
        } + (0 until 10).map { photo(100L + it, at(2026, 1, 1 + it)) }
        val recap = Memories.yearRecap(items, utc)!!
        assertEquals(MemoryKind.YearRecap(2025), recap.kind)
        assertEquals("recap-2025", recap.id)
        assertTrue(5L in recap.items)
        assertTrue(recap.items.size <= Memories.RECAP_HIGHLIGHTS)
    }

    @Test
    fun recapTakesSixtyFavouritesFirstThenSpreadsOverTheMonths() {
        val favourites = (0 until 20).map { photo(it.toLong(), at(2024, 1, 1 + it), favorite = true) }
        val others = (0 until 240).map { photo(1000L + it, at(2024, 1 + it / 20, 1 + it % 20)) }
        val recap = Memories.yearRecap(favourites + others, utc)!!
        assertTrue(recap.items.containsAll(favourites.map { it.fileId }))
        // The 40 places left over 12 months: a quota of 3 a month (40 / 12), every 6th photo of the 20 of a month.
        val months = recap.items.filter { it >= 1000 }.groupBy { (it - 1000) / 20 }
        assertEquals(12, months.size)
        assertTrue(months.values.all { it.map { id -> (id - 1000) % 20 } == listOf(0L, 6L, 12L) })
        assertEquals(20 + 12 * 3, recap.items.size)
    }

    @Test
    fun noRecapBelowThirtyPhotos() {
        assertNull(Memories.yearRecap((0 until 29).map { photo(it.toLong(), at(2025, 2, 1 + it % 28)) }, utc))
    }

    @Test
    fun aRecapYearCountsByTheDayWhereThePhotoWasTaken() {
        // Taken at 23:00 on 31 December in New York: 1 January in UTC.
        val ny = ZoneOffset.ofHours(-5)
        val late = LocalDateTime.of(2024, 12, 31, 23, 0).atOffset(ny).toEpochSecond()
        val items = (0 until 29).map { photo(it.toLong(), at(2024, 6, 1 + it % 28)) } +
            photo(99, late, offset = ny.totalSeconds)
        assertEquals(MemoryKind.YearRecap(2024), Memories.yearRecap(items, utc)?.kind)
        assertNull(Memories.yearRecap(items.dropLast(1) + photo(99, late), utc))
    }

    @Test
    fun computeOrdersTheStrip() {
        val today = LocalDate.of(2026, 12, 7)
        val onThisDay = (0 until 3).map { photo(it.toLong(), at(2025, 12, 7, 9 + it)) }
        val trip = (0 until 8).map { photo(10L + it, at(2026, 8, 1, 8 + it), place = "Rome") }
        // Five days apart: a year in review, but no trip.
        val year = (0 until 30).map { photo(100L + it, at(2026, 1 + it % 6, 1 + it / 6 * 5, 3)) }
        val snapshot = Memories.compute(onThisDay + trip + year, today, utc)
        assertEquals(
            listOf(MemoryKind.YearsAgo(1), MemoryKind.YearRecap(2026), MemoryKind.Trip(listOf("Rome"))),
            snapshot.strip.map { it.kind },
        )
        assertEquals(snapshot.trips.single(), snapshot.find(snapshot.trips.single().id))
        assertTrue(Memories.compute(emptyList(), today, utc).isEmpty)
    }

    @Test
    fun theStripHasAtMostTwelveCards() {
        val trips = (0 until 20).flatMap { t -> (0 until 8).map { photo(t * 100L + it, at(2000 + t, 4, 1, 8 + it)) } }
        assertEquals(Memories.STRIP_LIMIT, Memories.compute(trips, LocalDate.of(2026, 12, 7), utc).strip.size)
    }

    @Test
    fun albumNames() {
        assertEquals("Lisbon & Porto", Memories.albumName("Lisbon & Porto", emptySet(), "trip"))
        assertEquals("Lisbon & Porto (2)", Memories.albumName("Lisbon & Porto", setOf("Lisbon & Porto"), "trip"))
        assertEquals(
            "Lisbon & Porto (3)",
            Memories.albumName("Lisbon & Porto", setOf("Lisbon & Porto", "Lisbon & Porto (2)"), "trip"),
        )
        assertEquals("12-3-2024 – 15-3-2024", Memories.albumName("12/3/2024 – 15/3/2024", emptySet(), "trip"))
        assertEquals("-", Memories.albumName(" / ", emptySet(), "trip"))
        assertEquals("trip", Memories.albumName("  ", emptySet(), "trip"))
    }
}
