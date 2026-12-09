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

/** The order of the command palette's entries (as iOS `CommandPalette.rank`). */
class CommandPaletteTest {
    private val library = CommandPalette.Item(
        "go:library",
        "Library",
        CommandPalette.Kind.DESTINATION,
        CommandPalette.Action.Go("LIBRARY"),
        keywords = listOf("timeline"),
    )
    private val trash = CommandPalette.Item(
        "go:recently_deleted",
        "Recently deleted",
        CommandPalette.Kind.DESTINATION,
        CommandPalette.Action.Go("RECENTLY_DELETED"),
        keywords = listOf("trash", "bin"),
    )
    private val lisbonAlbum = CommandPalette.Item(
        "album:1",
        "Lisbon 2025",
        CommandPalette.Kind.ALBUM,
        CommandPalette.Action.OpenAlbum(1),
    )
    private val lisbon = CommandPalette.Item(
        "place:Lisbon",
        "Lisbon",
        CommandPalette.Kind.PLACE,
        CommandPalette.Action.OpenPlace("Lisbon"),
    )
    private val anna = CommandPalette.Item(
        "person:1",
        "Anna",
        CommandPalette.Kind.PERSON,
        CommandPalette.Action.OpenPerson(1),
    )
    private val items = listOf(library, trash, lisbonAlbum, lisbon, anna)

    @Test
    fun nothingTypedShowsTheRecentEntriesThenThePlacesOfTheApp() {
        assertEquals(
            listOf(anna, library, trash),
            CommandPalette.rank("", items, recents = listOf("person:1", "gone:1")),
        )
    }

    @Test
    fun keywordsFindPlacesOfTheApp() {
        assertEquals(listOf(trash), CommandPalette.rank("trash", items, emptyList()))
    }

    @Test
    fun theWholeNameComesFirstAndRecentEntriesRankHigher() {
        assertEquals(listOf(lisbon, lisbonAlbum), CommandPalette.rank("lisbon", items, emptyList()))
        assertEquals(listOf(lisbonAlbum, lisbon), CommandPalette.rank("lisb", items, listOf("album:1")))
    }

    @Test
    fun aSearchOfSeveralChipsComesFirstUnlessANameIsTypedExactly() {
        val understood = listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2019))
        val ranked = CommandPalette.rank("lisbon 2019", items, emptyList(), understood) {
            CommandPalette.searchItem(it, "Lisbon · 2019")
        }
        assertEquals(CommandPalette.Action.Search(understood), ranked.first().action)
        // The album "Lisbon 2025" typed in full stays first; its search comes right after it.
        val exact = listOf(SearchFilter.Place("Lisbon"), SearchDates.year(2025))
        val album = CommandPalette.rank("lisbon 2025", items, emptyList(), exact) {
            CommandPalette.searchItem(it, "Lisbon · 2025")
        }
        assertEquals(lisbonAlbum, album[0])
        assertEquals(CommandPalette.Action.Search(exact), album[1].action)
    }

    @Test
    fun recentEntriesKeepTheNewestEight() {
        val recents = (1..10).fold(emptyList<String>()) { recents, n -> CommandPalette.remembering("e$n", recents) }
        assertEquals(CommandPalette.RECENT_LIMIT, recents.size)
        assertEquals("e10", recents.first())
        assertEquals(listOf("e3", "e10"), CommandPalette.remembering("e3", recents).take(2))
    }
}
