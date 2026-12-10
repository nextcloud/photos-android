/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.domain.films.YearInReview.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The year in review (ported from photos-apple `YearInReviewTests`). */
class YearInReviewTest {
    private val lisbon = GeoPoint(38.7223, -9.1393)
    private val porto = GeoPoint(41.1579, -8.6291)
    private val madrid = GeoPoint(40.4168, -3.7038)

    @Suppress("LongParameterList")
    private fun item(
        id: Long,
        at: LocalDateTime,
        video: Boolean = false,
        favorite: Boolean = false,
        location: GeoPoint? = null,
        place: String? = null,
        country: String? = null,
        people: List<String> = emptyList(),
        labels: Set<String> = emptySet(),
    ) = YearReviewItem(
        fileId = id,
        time = at.toInstant(ZoneOffset.UTC).toEpochMilli(),
        day = at.toLocalDate(),
        isVideo = video,
        isFavorite = favorite,
        location = location,
        place = place,
        country = country,
        people = people,
        labels = labels,
    )

    private fun day(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0) =
        LocalDateTime.of(year, month, day, hour, minute)

    @Test
    fun distancesAreGreatCircleKilometres() {
        assertEquals(274.0, TravelRoute.distance(lisbon, porto), 3.0)
        assertEquals(503.0, TravelRoute.distance(lisbon, madrid), 5.0)
        assertEquals(0.0, TravelRoute.distance(lisbon, lisbon), 0.0)
    }

    @Test
    fun travelStatsCountPlacesAndCountriesMostPhotographedFirst() {
        val stats = TravelStats.of(
            listOf(
                TravelStats.Sample(lisbon, 0, "Lisbon", "Portugal"),
                TravelStats.Sample(lisbon, 1000, "Lisbon", "Portugal"),
                TravelStats.Sample(madrid, 86_400_000L * 30, "Madrid", "Spain"),
                TravelStats.Sample(null, 86_400_000L * 60, " ", null),
            ),
        )
        assertEquals(listOf("Lisbon", "Madrid"), stats.places)
        assertEquals(listOf("Portugal", "Spain"), stats.countries)
        assertEquals(TravelRoute.distance(lisbon, madrid), stats.kilometres, 1.0)
    }

    @Test
    fun theNumbersOfAYear() {
        val items = (0 until 12).map { item(100L + it, day(2025, 7, 14, 8, it), favorite = it == 3) } +
            (1..5).map { item(200L + it, day(2025, 3, it)) } +
            item(300, day(2025, 3, 9), video = true) +
            item(400, day(2024, 12, 31))
        val review = YearInReview.of(2025, items)
        assertEquals(17, review.photos)
        assertEquals(1, review.videos)
        assertEquals(1, review.favorites)
        assertEquals(7, review.activeDays)
        assertEquals(12, review.busiestDay?.count)
        assertEquals(103L, review.busiestDay?.cover)
        assertEquals(LocalDate.of(2025, 7, 14), review.busiestDay?.date)
        assertEquals(5, review.longestStreak?.days)
        assertEquals(LocalDate.of(2025, 3, 1), review.longestStreak?.start)
        assertEquals(YearInReview.Month(7, 12), review.topMonth)
        assertEquals(6, review.months[2])
        assertEquals(12, review.months[6])
        assertEquals(103L, review.bestOf.first())
        assertEquals(9, review.bestOf.size)
        assertFalse(300L in review.bestOf)
        assertEquals(listOf(Card.INTRO, Card.BUSIEST_DAY, Card.STREAK, Card.FAVORITES, Card.BEST_OF), review.cards)
    }

    @Test
    fun peopleAreNamedOnlyAndHiddenPeopleStayHidden() {
        val items = listOf(
            item(1, day(2025, 1, 1), people = listOf("Ada", "17")),
            item(2, day(2025, 1, 2), people = listOf("Ada", "Ada")),
            item(3, day(2025, 1, 3), people = listOf("Grace")),
            item(4, day(2025, 1, 4), people = listOf("Secret")),
            item(5, day(2025, 1, 5), people = listOf("Secret")),
        )
        val review = YearInReview.of(2025, items, hiddenPeople = setOf("Secret"))
        assertEquals(listOf("Ada", "Grace"), review.people.map { it.name })
        assertEquals(2, review.people.first().count)
        assertTrue(Card.PEOPLE in review.cards)
    }

    @Test
    fun petsSnowAndBeachComeFromTheDevicesLabels() {
        val items = (1..4).map { item(it.toLong(), day(2025, 2, it), labels = setOf("dog", "grass")) } +
            item(10, day(2025, 1, 20), labels = setOf("snow", "mountain")) +
            item(11, day(2025, 12, 1), labels = setOf("snow")) +
            item(12, day(2025, 8, 3), labels = setOf("beach", "sky")) +
            item(13, day(2025, 3, 3), labels = setOf("cat"))
        val review = YearInReview.of(2025, items)
        assertEquals(listOf("dog", "cat"), review.pets.map { it.name })
        assertEquals(4, review.pets.first().count)
        assertEquals(10L, review.firstSnow?.fileId)
        assertEquals(12L, review.firstBeach?.fileId)
        assertTrue(review.cards.containsAll(listOf(Card.PETS, Card.FIRST_SNOW, Card.FIRST_BEACH)))
        val plain = YearInReview.of(2025, items.map { it.copy(labels = emptySet()) })
        assertFalse(Card.PETS in plain.cards || Card.FIRST_SNOW in plain.cards)
    }

    @Test
    fun travelNeedsMoreThanOnePlaceOrAJourney() {
        val home = listOf(
            item(1, day(2025, 1, 1), location = lisbon, place = "Lisbon"),
            item(2, day(2025, 1, 2), location = lisbon, place = "Lisbon"),
        )
        assertFalse(Card.TRAVEL in YearInReview.of(2025, home).cards)
        val away = home + item(3, day(2025, 4, 1), location = porto, place = "Porto", country = "Portugal")
        val review = YearInReview.of(2025, away)
        assertTrue(Card.TRAVEL in review.cards)
        assertEquals(listOf("Lisbon", "Porto"), review.travel.places)
        assertTrue(review.travel.kilometres > 270)
    }

    @Test
    fun theReviewIsOfferedAroundNewYear() {
        assertEquals(2025, YearInReview.seasonalYear(LocalDate.of(2025, 12, 2)))
        assertEquals(2025, YearInReview.seasonalYear(LocalDate.of(2026, 1, 20)))
        assertNull(YearInReview.seasonalYear(LocalDate.of(2026, 2, 1)))
        assertNull(YearInReview.seasonalYear(LocalDate.of(2026, 11, 30)))
    }
}
