/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.companion

import com.nextcloud.photos.core.model.WatchDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** What the phone sends to the watch (SPEC §10, as photos-apple `CompanionPlansTests`). */
class WatchDigestPlanTest {
    private val day = LocalDate.of(2026, 12, 10)

    private fun photo(id: Long, year: Int = 2020, favorite: Boolean = false) = WatchCandidate(
        fileId = id,
        etag = "e$id",
        captureTime = LocalDate.of(year, 12, 10).atStartOfDay().toEpochSecond(ZoneOffset.UTC) + id,
        favorite = favorite,
    )

    @Test
    fun onThisDayIsNewestFirstAndSpreadOverAllYears() {
        val photos = (1L..24L).map { photo(it, year = 2000 + it.toInt()) }
        val selection = WatchDigestPlan.select(photos, favorites = emptyList(), day = day)
        assertEquals(WatchDigestPlan.ON_THIS_DAY_LIMIT, selection.onThisDay.size)
        assertEquals(24L, selection.onThisDay.first().fileId)
        // Every second one: the oldest years are in it too.
        assertEquals(listOf(24L, 22L, 20L), selection.onThisDay.take(3).map { it.fileId })
        assertEquals(2L, selection.onThisDay.last().fileId)
    }

    @Test
    fun theNewestMemoryFillsInOnDaysWithoutOnThisDay() {
        val selection = WatchDigestPlan.select(emptyList(), listOf(photo(7)), emptyList(), day)
        assertEquals(listOf(7L), selection.onThisDay.map { it.fileId })
    }

    @Test
    fun favouritesLeaveOutTodaysAndStopAtTheLimit() {
        val favorites = (1L..20L).map { photo(it, favorite = true) }
        val selection = WatchDigestPlan.select(listOf(photo(1, favorite = true)), favorites = favorites, day = day)
        assertEquals((2L..13L).toList(), selection.favorites.map { it.fileId })
    }

    @Test
    fun photoOfTheDayPrefersTodaysFavouritesAndChangesDaily() {
        val today = listOf(photo(1), photo(2, favorite = true), photo(3, favorite = true))
        val first = WatchDigestPlan.select(today, favorites = emptyList(), day = day).photoOfTheDay
        val next = WatchDigestPlan.select(today, favorites = emptyList(), day = day.plusDays(1)).photoOfTheDay
        assertTrue(first!!.favorite)
        assertTrue(next!!.favorite)
        assertTrue(first.fileId != next.fileId)
        // The same all day.
        assertEquals(first, WatchDigestPlan.select(today.reversed(), favorites = emptyList(), day = day).photoOfTheDay)
    }

    @Test
    fun photoOfTheDayFallsBackToTodayThenFavourites() {
        assertEquals(
            1L,
            WatchDigestPlan.select(listOf(photo(1)), favorites = emptyList(), day = day).photoOfTheDay?.fileId,
        )
        assertEquals(
            5L,
            WatchDigestPlan.select(emptyList(), favorites = listOf(photo(5)), day = day).photoOfTheDay?.fileId,
        )
        assertNull(WatchDigestPlan.select(emptyList(), favorites = emptyList(), day = day).photoOfTheDay)
    }

    @Test
    fun yearsAgoCountsCalendarYearsWhereThePhotoWasTaken() {
        // 31 December 2023 23:30 in Lisbon is 1 January 2024 in Tokyo; the photo's own offset decides.
        val instant = LocalDate.of(2023, 12, 31).atTime(23, 30).toEpochSecond(ZoneOffset.UTC)
        val photo = WatchDigest.Photo(1, WatchDigest.Section.ON_THIS_DAY, instant, offset = 0, file = "1-e.jpg")
        assertEquals(3, WatchDigestPlan.yearsAgo(photo, day, ZoneOffset.ofHours(9)))
        assertEquals(2, WatchDigestPlan.yearsAgo(photo.copy(offset = null), day, ZoneOffset.ofHours(9)))
    }

    @Test
    fun aStaleDigestShowsAFavouriteAndALockedOneNothing() {
        val onThisDay = WatchDigest.Photo(1, WatchDigest.Section.ON_THIS_DAY, 0, file = "1-a.jpg")
        val favorite = WatchDigest.Photo(2, WatchDigest.Section.FAVORITES, 0, favorite = true, file = "2-b.jpg")
        val digest = WatchDigest(day.toEpochDay(), photos = listOf(onThisDay, favorite), photoOfTheDay = 1)
        assertEquals(onThisDay, WatchDigestPlan.photoOfTheDay(digest, day))
        assertEquals(favorite, WatchDigestPlan.photoOfTheDay(digest, day.plusDays(1)))
        assertNull(WatchDigestPlan.photoOfTheDay(digest.copy(locked = true), day))
    }

    @Test
    fun fileNamesStayInsideTheWatchFolder() {
        val name = WatchDigest.fileName(42, "\"5f3a/../x\"")
        assertEquals("42-5f3ax.jpg", name)
        assertTrue(WatchDigest.isValidFileName(name))
        assertFalse(WatchDigest.isValidFileName("../42-a.jpg"))
        assertFalse(WatchDigest.isValidFileName("a/b.jpg"))
        assertFalse(WatchDigest.isValidFileName(".hidden.jpg"))
        assertFalse(WatchDigest.isValidFileName("42-a.png"))
        assertFalse(WatchDigest.isValidFileName("1".repeat(70) + ".jpg"))
    }

    @Test
    fun digestRoundTripsAndIgnoresUnknownFields() {
        val digest = WatchDigest(
            20_000,
            "3 years ago",
            listOf(WatchDigest.Photo(1, WatchDigest.Section.FAVORITES, 10, 3600, "Lisbon", true, "1-a.jpg")),
            photoOfTheDay = 1,
        )
        assertEquals(digest, WatchDigest.decode(digest.encode()))
        assertEquals(WatchDigest(5), WatchDigest.decode("""{"day":5,"future":true}"""))
        assertNull(WatchDigest.decode("not json"))
    }
}
