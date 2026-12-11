/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.domain.extras.DailyPhotoChoice.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The photo of the day (SPEC §8, as photos-apple `PhotoOfTheDayTests` and `PhotoOfTheDayNotificationTests`). */
class PhotoOfTheDayTest {
    private val today = LocalDate.of(2026, 11, 24)

    private fun candidate(
        id: Long,
        date: LocalDate,
        favorite: Boolean = false,
        name: String = "IMG.jpg",
        mime: String = "image/jpeg",
        people: Boolean = false,
    ) = DailyPhotoCandidate(id, date, isFavorite = favorite, name = name, mimeType = mime, hasPeople = people)

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day)

    @Test
    fun prefersThisVeryDayInAnEarlierYear() {
        val choice = PhotoOfTheDay.choose(
            today,
            onThisDay = listOf(candidate(1, day(2023, 11, 22), favorite = true), candidate(2, day(2021, 11, 24))),
            favorites = listOf(candidate(9, day(2020, 1, 1), favorite = true)),
            recentlyShown = emptySet(),
        )!!
        assertEquals(2L, choice.fileId)
        assertEquals(Reason.YearsAgo(5), choice.reason)
    }

    @Test
    fun nearbyDaysWhenTheDayItselfHasNothingGood() {
        val choice = PhotoOfTheDay.choose(
            today,
            onThisDay = listOf(
                candidate(1, day(2023, 11, 22)),
                candidate(2, day(2021, 11, 24), name = "Screenshot 2021-11-24.png"),
            ),
            favorites = emptyList(),
            recentlyShown = emptySet(),
        )!!
        assertEquals(1L, choice.fileId)
        assertEquals(Reason.AroundThisDay(3), choice.reason)
    }

    @Test
    fun favouritesAndPeopleWinAmongTheSameDay() {
        val photos = listOf(
            candidate(1, day(2020, 11, 24)),
            candidate(2, day(2019, 11, 24), people = true),
            candidate(3, day(2018, 11, 24), favorite = true),
        )
        assertEquals(3L, PhotoOfTheDay.choose(today, photos, emptyList(), emptySet())?.fileId)
        assertEquals(2L, PhotoOfTheDay.choose(today, photos.take(2), emptyList(), emptySet())?.fileId)
    }

    @Test
    fun fallsBackToAFavouriteNotShownLately() {
        val favorites =
            listOf(candidate(7, day(2015, 2, 3), favorite = true), candidate(8, day(2016, 4, 5), favorite = true))
        val choice = PhotoOfTheDay.choose(today, emptyList(), favorites, recentlyShown = setOf(7L))!!
        assertEquals(8L, choice.fileId)
        assertEquals(Reason.Favorite, choice.reason)
        // Everything was shown lately: a repeat is better than nothing.
        assertNotNull(PhotoOfTheDay.choose(today, emptyList(), favorites, recentlyShown = setOf(7L, 8L)))
    }

    @Test
    fun screenshotsTinyImagesAndThisYearsPhotosAreNeverChosen() {
        val photos = listOf(
            candidate(1, day(2020, 11, 24), name = "Screenshot 2020-11-24 at 10.00.00.jpg"),
            candidate(2, day(2020, 11, 24), mime = "image/png"),
            DailyPhotoCandidate(3, day(2020, 11, 24), width = 300, height = 200),
            candidate(4, day(2026, 11, 24)),
        )
        assertNull(PhotoOfTheDay.choose(today, photos, emptyList(), emptySet()))
    }

    @Test
    fun panoramasScoreLower() {
        val panorama = DailyPhotoCandidate(1, day(2020, 11, 24), width = 12_000, height = 3_000)
        val photo = DailyPhotoCandidate(2, day(2020, 11, 24))
        assertTrue(PhotoOfTheDay.quality(panorama) < PhotoOfTheDay.quality(photo))
        assertEquals(2L, PhotoOfTheDay.choose(today, listOf(panorama, photo), emptyList(), emptySet())?.fileId)
    }

    @Test
    fun theChoiceIsStableForADayAndVariesBetweenDays() {
        val favorites = (1..20).map { candidate(it.toLong(), day(2015, 1, it), favorite = true) }
        val first = PhotoOfTheDay.choose(today, emptyList(), favorites, emptySet())
        assertEquals(first, PhotoOfTheDay.choose(today, emptyList(), favorites, emptySet()))
        val week = (1L..7L).mapNotNull {
            PhotoOfTheDay.choose(today.plusDays(it), emptyList(), favorites, emptySet())?.fileId
        }
        assertTrue(week.toSet().size > 1)
    }

    @Test
    fun theTieBreakIsIosHashOfTheDay() {
        assertEquals(9458L, PhotoOfTheDay.dayNumber(today))
        // SplitMix64 of iOS `PhotoOfTheDay.mix`, worked out independently.
        assertEquals(0x62f4_3e46_1293_b344UL, PhotoOfTheDay.mix(9458, 42))
    }

    @Test
    fun theOnThisDayPoolIsThreeDaysAroundTheDateInEarlierYears() {
        assertTrue(PhotoOfTheDay.isAroundThisDay(day(2020, 11, 27), today))
        assertTrue(PhotoOfTheDay.isAroundThisDay(day(2025, 11, 21), today))
        assertFalse(PhotoOfTheDay.isAroundThisDay(day(2020, 11, 28), today))
        assertFalse(PhotoOfTheDay.isAroundThisDay(day(2026, 11, 24), today))
        // Over the turn of the year.
        assertTrue(PhotoOfTheDay.isAroundThisDay(day(2024, 1, 2), day(2026, 12, 31)))
        assertTrue(PhotoOfTheDay.isAroundThisDay(day(2023, 12, 30), day(2026, 1, 1)))
    }

    @Test
    fun theNextFireIsTodayWhenTheTimeIsStillToCome() {
        val minutes = 9 * 60 + 30
        assertEquals(
            LocalDateTime.of(2026, 11, 24, 9, 30),
            PhotoOfTheDay.nextFire(LocalDateTime.of(2026, 11, 24, 8, 0), minutes),
        )
        assertEquals(
            LocalDateTime.of(2026, 11, 25, 9, 30),
            PhotoOfTheDay.nextFire(LocalDateTime.of(2026, 11, 24, 20, 0), minutes),
        )
        assertEquals(24 * 60 - 1, PhotoOfTheDay.clampTime(25 * 60))
    }

    @Test
    fun historyCountsOnlyEarlierDaysWithinTheWindow() {
        val history = mapOf(
            day(2026, 11, 20) to 1L,
            day(2026, 11, 24) to 2L,
            day(2026, 11, 25) to 3L,
            day(2026, 8, 1) to 4L,
        )
        assertEquals(setOf(1L), PhotoOfTheDay.recentlyShown(history, today))
        assertEquals(
            setOf(day(2026, 11, 20), day(2026, 11, 24), day(2026, 11, 25)),
            PhotoOfTheDay.pruned(history, today).keys,
        )
    }
}
