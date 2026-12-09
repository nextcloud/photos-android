/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.util.Locale

/** Suggestions and chips (SR-1, SR-2), as iOS `SearchSuggestions` and `SearchCommit`. */
class SearchSuggestionsTest {
    private val today = LocalDate.of(2026, 3, 15)
    private val anna = SearchFilter.Person(1, "Anna")
    private val johanna = SearchFilter.Person(2, "Johanna")
    private val beach = SearchFilter.Tag(7, "Beach")
    private val summer = SearchFilter.Album(3, "Summer in Évora")
    private val vocabulary = SearchVocabulary(
        places = listOf("Lisbon", "Évora", "Portugal", "Annaberg"),
        people = listOf(johanna, anna),
        tags = listOf(beach),
        albums = listOf(summer),
        keywords = listOf("videos" to SearchFilter.Videos, "favourites" to SearchFilter.Favorites),
    )

    private fun suggest(query: String) = SearchSuggestions.suggestions(query, vocabulary, today, Locale.ENGLISH)

    @Test
    fun groupsInOrderPrefixBeforeInsideAndTheWordsLast() {
        assertEquals(
            listOf(SearchFilter.Place("Annaberg"), anna, johanna, SearchFilter.Text("anna")),
            suggest("anna"),
        )
    }

    @Test
    fun caseAndDiacriticsAreIgnored() {
        assertEquals(
            listOf(SearchFilter.Place("Évora"), summer, SearchFilter.Text("evora")),
            suggest("evora"),
        )
    }

    @Test
    fun datesComeFirst() {
        assertEquals(
            listOf(SearchDates.month(2023, Month.JUNE), SearchFilter.Text("june 2023")),
            suggest("june 2023"),
        )
    }

    @Test
    fun keywordsNeedThreeLetters() {
        assertEquals(listOf(SearchFilter.Text("vi")), suggest("vi"))
        assertEquals(listOf(SearchFilter.Videos, SearchFilter.Text("vid")), suggest("vid"))
    }

    @Test
    fun blankSuggestsNothing() {
        assertEquals(emptyList<SearchFilter>(), suggest("  "))
    }

    @Test
    fun atMostSixPerGroup() {
        val many = SearchVocabulary(places = (1..10).map { "Place $it" })
        val places = SearchSuggestions.suggestions(
            "place",
            many,
            today,
            Locale.ENGLISH,
        ).filterIsInstance<SearchFilter.Place>()
        assertEquals(SearchSuggestions.PER_GROUP, places.size)
    }

    @Test
    fun aDateOrMediaKindReplacesTheOneThere() {
        val chips = SearchChips.add(listOf(SearchDates.year(2020), SearchFilter.Videos, anna), SearchDates.year(2021))
        assertEquals(listOf(SearchFilter.Videos, anna, SearchDates.year(2021)), chips)
        assertEquals(
            listOf(anna, SearchDates.year(2021), SearchFilter.Photos),
            SearchChips.add(chips, SearchFilter.Photos),
        )
        assertEquals(listOf(anna, johanna), SearchChips.add(listOf(anna), johanna, anna))
    }

    @Test
    fun replaceKeepsThePlaceAndDropsDuplicates() {
        assertEquals(listOf(johanna, beach), SearchChips.replace(listOf(anna, beach), anna, johanna))
        assertEquals(listOf(johanna), SearchChips.replace(listOf(anna, johanna), anna, johanna))
    }

    @Test
    fun returnTakesTheTopSuggestionThatIsNotAChipYet() {
        assertEquals(SearchFilter.Place("Annaberg"), SearchChips.commit("anna", suggest("anna"), emptyList()))
        assertEquals(anna, SearchChips.commit("anna", suggest("anna"), listOf(SearchFilter.Place("Annaberg"))))
        assertEquals(SearchFilter.Text("img_1"), SearchChips.commit("img_1", suggest("img_1"), emptyList()))
        assertNull(SearchChips.commit(" ", emptyList(), emptyList()))
        assertNull(SearchChips.commit("img", listOf(SearchFilter.Text("img")), listOf(SearchFilter.Text("img"))))
    }

    @Test
    fun chipsSurviveEncoding() {
        val chips =
            listOf(anna, beach, summer, SearchDates.year(2020), SearchFilter.Favorites, SearchFilter.Text("a\"b"))
        assertEquals(chips, SearchFilter.decode(SearchFilter.encode(chips)))
        assertNull(SearchFilter.decode("place:Lisbon"))
    }
}
