/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Photos only known as album members in search (iOS
 * `AlbumSearchTests.photosOfSharedAlbumsThatAreNotInTheIndexAreFound`).
 */
class AlbumOnlySearchTest {
    private val zone = ZoneOffset.UTC
    private val beach = AlbumOnlySearch.Photo(
        name = "beach.jpg",
        place = "Zürich",
        albumTitles = listOf("Family"),
        albumIds = setOf(1),
        captureTime = 5000,
        video = false,
        favorite = false,
    )
    private val dinner = beach.copy(name = "dinner.jpg", place = null, captureTime = 3000)

    private fun found(photo: AlbumOnlySearch.Photo, vararg chips: SearchFilter) =
        AlbumOnlySearch.matches(photo, chips.toList(), zone)

    @Test
    fun byTheAlbumsTitleTheirNameOrPlace() {
        assertTrue(found(beach, SearchFilter.Text("family")))
        assertTrue(found(beach, SearchFilter.Text("beach")))
        // Diacritics ignored.
        assertTrue(found(beach, SearchFilter.Text("zurich")))
        assertTrue(found(dinner, SearchFilter.Text("family dinner")))
        assertFalse(found(beach, SearchFilter.Text("family dinner")))
    }

    @Test
    fun byTheAlbumChipWithTheOtherCriteria() {
        val family = SearchFilter.Album(1, "Family")
        assertTrue(found(beach, family))
        assertFalse(found(beach, SearchFilter.Album(2, "Other")))
        assertTrue(found(beach, family, SearchFilter.Place("Zürich")))
        assertFalse(found(dinner, family, SearchFilter.Place("Zürich")))
        val firstDay = SearchFilter.DateRange(LocalDate.ofEpochDay(0), LocalDate.ofEpochDay(1))
        val nextDay = SearchFilter.DateRange(LocalDate.ofEpochDay(1), LocalDate.ofEpochDay(2))
        assertTrue(found(beach, SearchFilter.Text("family"), firstDay))
        assertFalse(found(beach, SearchFilter.Text("family"), nextDay))
        assertFalse(found(beach, family, SearchFilter.Videos))
        assertTrue(found(beach, family, SearchFilter.Photos))
        assertFalse(found(beach, family, SearchFilter.Favorites))
    }

    @Test
    fun otherSearchesStayInTheLibrary() {
        assertFalse(found(beach, SearchFilter.Place("Zürich")))
        assertFalse(found(beach, SearchFilter.Photos))
        // People, tags, ratings and cameras belong to own files.
        assertFalse(found(beach, SearchFilter.Text("family"), SearchFilter.Person(1, "Anna")))
        assertFalse(found(beach, SearchFilter.Text("family"), SearchFilter.Camera("Fujifilm X100V")))
        assertFalse(AlbumOnlySearch.applies(listOf(SearchFilter.Album(1, "Family"), SearchFilter.Rating(3))))
    }
}
