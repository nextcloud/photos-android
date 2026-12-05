/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AlbumSortingTest {
    private val lisbon = Album(1, "Lisbon", dateEnd = 300, lastModified = 1000)
    private val berlin = Album(2, "berlin", dateEnd = 500, lastModified = 900)
    private val empty = Album(3, "Ärzte", dateEnd = null)
    private val rome = Album(4, "Rome", dateEnd = 100, lastModified = null)
    private val albums = listOf(lisbon, berlin, empty, rome)

    private fun names(order: AlbumSortOrder, lastModified: Boolean = true) =
        AlbumSorting.sorted(albums, order, lastModified, Locale.GERMAN).map { it.name }

    @Test
    fun byNameIgnoresCaseAndAccents() {
        assertEquals(listOf("Ärzte", "berlin", "Lisbon", "Rome"), names(AlbumSortOrder.NAME))
    }

    @Test
    fun byDateNewestPhotosFirstAndAlbumsWithoutPhotosLast() {
        assertEquals(listOf("berlin", "Lisbon", "Rome", "Ärzte"), names(AlbumSortOrder.DATE))
    }

    @Test
    fun recentlyChangedFallsBackToThePhotos() {
        assertEquals(listOf("Lisbon", "berlin", "Rome", "Ärzte"), names(AlbumSortOrder.RECENT))
    }

    @Test
    fun withoutModificationTimesRecentIsByDate() {
        assertEquals(names(AlbumSortOrder.DATE), names(AlbumSortOrder.RECENT, lastModified = false))
        assertEquals(AlbumSortOrder.DATE, AlbumSorting.effective(AlbumSortOrder.RECENT, hasLastModified = false))
        assertEquals(listOf(AlbumSortOrder.NAME, AlbumSortOrder.DATE), AlbumSorting.choices(hasLastModified = false))
        assertEquals(AlbumSortOrder.entries, AlbumSorting.choices(hasLastModified = true))
    }

    @Test
    fun albumPhotosOldestFirstByDefault() {
        assertEquals(AlbumPhotosSortOrder.OLDEST, AlbumPhotosSortOrder.DEFAULT)
        assertEquals(listOf(1, 2, 3), AlbumSorting.photos(listOf(3, 2, 1), AlbumPhotosSortOrder.OLDEST))
        assertEquals(listOf(3, 2, 1), AlbumSorting.photos(listOf(3, 2, 1), AlbumPhotosSortOrder.NEWEST))
        assertEquals(AlbumPhotosSortOrder.NEWEST, AlbumPhotosSortOrder.fromKey("newest"))
    }

    @Test
    fun settingKeysAreTheWebApps() {
        assertEquals(listOf("recent", "name", "date"), AlbumSortOrder.entries.map { it.key })
        assertEquals(AlbumSortOrder.NAME, AlbumSortOrder.fromKey("name"))
        assertEquals(null, AlbumSortOrder.fromKey("bogus"))
    }
}
