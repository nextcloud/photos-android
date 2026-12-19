/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import org.junit.Assert.assertEquals
import org.junit.Test

/** The recent searches (iOS `SearchStateTests` recents). */
class RecentSearchesTest {
    private val lisbon = listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2019))

    @Test
    fun newestFirstWithoutTheSameSearchTwice() {
        val recents = RecentSearches()
            .add(lisbon)
            .add(listOf(SearchFilter.Videos))
            .add(lisbon.reversed())
        assertEquals(listOf(lisbon.reversed(), listOf(SearchFilter.Videos)), recents.entries)
    }

    @Test
    fun atMostEightAndEmptySearchesAreNotKept() {
        val recents = (1..10).fold(RecentSearches()) { recents, n -> recents.add(listOf(SearchFilter.Text("w$n"))) }
            .add(emptyList())
        assertEquals(RecentSearches.LIMIT, recents.entries.size)
        assertEquals(listOf(SearchFilter.Text("w10")), recents.entries.first())
    }

    @Test
    fun removeOne() {
        val recents = RecentSearches().add(lisbon).add(listOf(SearchFilter.Videos)).remove(lisbon.reversed())
        assertEquals(listOf(listOf(SearchFilter.Videos)), recents.entries)
    }

    @Test
    fun storedSearchesWithUnknownChipsAreLeftOut() {
        val stored = SearchFilter.encodeSearches(listOf(lisbon, listOf(SearchFilter.Favorites)))
        assertEquals(listOf(lisbon, listOf(SearchFilter.Favorites)), SearchFilter.decodeSearches(stored))
        val newer = """[[{"type":"label","word":"beach"},{"type":"favorites"}],[{"type":"videos"}]]"""
        assertEquals(listOf(listOf(SearchFilter.Videos)), SearchFilter.decodeSearches(newer))
        // Ratings (SPEC §7.8) and cameras are kept.
        val camera = """[[{"type":"camera","name":"X100V"}]]"""
        assertEquals(listOf(listOf(SearchFilter.Camera("X100V"))), SearchFilter.decodeSearches(camera))
        val rated = """[[{"type":"rating","stars":4},{"type":"favorites"}]]"""
        assertEquals(
            listOf(listOf(SearchFilter.Rating(4), SearchFilter.Favorites)),
            SearchFilter.decodeSearches(rated),
        )
        assertEquals(emptyList<List<SearchFilter>>(), SearchFilter.decodeSearches("not json"))
    }
}
