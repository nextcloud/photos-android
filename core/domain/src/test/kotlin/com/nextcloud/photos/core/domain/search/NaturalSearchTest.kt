/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** Searches typed in words, read into chips (iOS `NaturalSearchTests`, without ratings and labels). */
class NaturalSearchTest {
    /** Wednesday, 25 November 2026, as iOS. */
    private val context = DatePhrases.Context(LocalDate.of(2026, 11, 25), Locale.UK)
    private val anna = SearchFilter.Person(1, "Anna Schmidt")
    private val ben = SearchFilter.Person(2, "Ben")
    private val jan = SearchFilter.Person(3, "Jan")
    private val holiday = SearchFilter.Tag(7, "Holiday")
    private val summer = SearchFilter.Album(10, "Summer")
    private val roadTrip = SearchFilter.Album(11, "Road trip")
    private val lisbon2025 = SearchFilter.Album(12, "Lisbon 2025")
    private val vocabulary = SearchVocabulary(
        places = listOf("Lisbon", "New York", "São Paulo", "Paris"),
        people = listOf(anna, ben, jan),
        tags = listOf(holiday),
        albums = listOf(summer, roadTrip, lisbon2025),
    )

    private fun read(query: String) = NaturalSearch.interpret(query, vocabulary, context)

    private fun days(from: LocalDate, until: LocalDate) = SearchFilter.DateRange(from, until)

    @Test
    fun theExampleSentenceBecomesFourChips() {
        assertEquals(
            listOf(SearchFilter.Videos, anna, SearchFilter.Place("Paris"), SearchDates.year(2023)),
            read("videos of anna in paris 2023"),
        )
        assertEquals(
            listOf(
                SearchFilter.Videos,
                anna,
                days(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 9, 1)),
                SearchFilter.Text("beach"),
            ),
            read("videos of Anna last summer beach"),
        )
    }

    @Test
    fun placesYearsFavouritesAndPeople() {
        assertEquals(listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2019)), read("Lisbon 2019"))
        assertEquals(listOf(SearchFilter.Favorites, anna), read("favourites of Anna"))
        assertEquals(listOf(SearchFilter.Place("New York")), read("photos in new york"))
        // Diacritics and possessives do not matter.
        assertEquals(listOf(anna, SearchFilter.Place("São Paulo")), read("Anna's pictures from Sao Paulo"))
        // A tag, and an album only next to the word "album".
        assertEquals(listOf(holiday, SearchFilter.Text("dogs")), read("holiday dogs"))
        assertEquals(listOf(roadTrip), read("album road trip"))
        assertEquals(listOf(summer), read("summer album"))
    }

    @Test
    fun anAlbumNamedLikeAPlaceDoesNotHideThePlace() {
        assertEquals(listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2025)), read("Lisbon 2025"))
        assertEquals(listOf(lisbon2025), read("album lisbon 2025"))
    }

    @Test
    fun aPersonAfterWithBeatsAMonth() {
        assertEquals(listOf(jan), read("with jan"))
        assertEquals(listOf(SearchDates.month(2020, java.time.Month.JANUARY)), read("jan 2020"))
    }

    /** As iOS `NaturalSearchTests.ratingsAndMediaKinds` (without the labels of SR-7, which stay words here). */
    @Test
    fun ratings() {
        assertEquals(listOf(SearchFilter.Rating(5)), read("5 stars"))
        assertEquals(listOf(SearchFilter.Rating(4), SearchFilter.Text("beach")), read("4+ stars beach"))
        assertEquals(listOf(SearchFilter.Rating(3)), read("★★★"))
        assertEquals(listOf(SearchFilter.Rating(2)), read("rated 2"))
        assertEquals(listOf(SearchFilter.Rating(3)), read("at least 3 stars"))
        assertEquals(listOf(SearchFilter.Rating(3), SearchFilter.Text("snow")), read("three-star snow"))
        assertEquals(listOf(SearchFilter.Rating(4)), read("2 stars or more 4 stars"))
        assertEquals(listOf(SearchFilter.Favorites, SearchFilter.Rating(4)), read("favourites 4 stars or better"))
    }

    @Test
    fun mediaKinds() {
        assertEquals(listOf(SearchFilter.Photos), read("photos only"))
        assertEquals(listOf(SearchFilter.Photos), read("no videos"))
        assertEquals(listOf(SearchFilter.Videos, ben), read("clips with Ben"))
    }

    @Test
    fun theWordsOfTheUsersLanguageCountToo() {
        val german = vocabulary.copy(
            keywords = listOf(
                "favoriten" to SearchFilter.Favorites,
                "videos" to SearchFilter.Videos,
                "fotos" to SearchFilter.Photos,
            ),
        )
        assertEquals(
            listOf(SearchFilter.Favorites, SearchFilter.Place("Paris")),
            NaturalSearch.interpret("Favoriten Fotos Paris", german, context),
        )
    }

    @Test
    fun wordsThatAreNotUnderstoodStayFreeText() {
        assertEquals(listOf(SearchFilter.Text("IMG_1234")), read("IMG_1234"))
        assertEquals(listOf(anna, SearchFilter.Text("birthday cake")), read("Anna birthday cake"))
        assertFalse(NaturalSearch.saysMore(read("vacation")))
        assertFalse(NaturalSearch.saysMore(read("Lisbon")))
        assertTrue(NaturalSearch.saysMore(read("Lisbon 2019")))
        assertTrue(NaturalSearch.saysMore(read("Anna birthday")))
    }
}
