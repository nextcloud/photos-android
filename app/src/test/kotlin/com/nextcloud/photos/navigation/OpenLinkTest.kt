/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.navigation3.runtime.NavKey
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.home.MainTab
import com.nextcloud.photos.home.OpenCollection
import com.nextcloud.photos.openLink
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a link leads (SPEC §4.6): from the Library's root, in the right tab. */
class OpenLinkTest {
    private var tab: MainTab? = null
    private var collection: OpenCollection? = null

    private fun open(target: LinkTarget, stack: MutableList<NavKey> = mutableListOf(HomeRoute, SettingsRoute)) =
        stack.also { it.openLink(target, onTab = { tab = it }, onCollection = { collection = it }) }

    @Test
    fun aPhotoOpensInTheViewerOverTheLibrary() {
        assertEquals(listOf(HomeRoute, ViewerRoute(42)), open(LinkTarget.Photo(42)))
    }

    @Test
    fun aMemoryAndOnThisDay() {
        assertEquals(listOf(HomeRoute, MemoryRoute("years-3")), open(LinkTarget.Memory("years-3")))
        assertEquals(listOf(HomeRoute, AllMemoriesRoute), open(LinkTarget.OnThisDay))
    }

    @Test
    fun anAlbumOpensInCollections() {
        assertEquals(listOf(HomeRoute), open(LinkTarget.Album(7)))
        assertEquals(MainTab.COLLECTIONS, tab)
        assertEquals(OpenCollection.Album(7), collection)
    }

    @Test
    fun aPlaceOpensItsPhotosInCollections() {
        assertEquals(listOf(HomeRoute), open(LinkTarget.Place("Lisbon")))
        assertEquals(MainTab.COLLECTIONS, tab)
        assertEquals(OpenCollection.MapPhotos(MapSelection.OfPlace("Lisbon")), collection)
    }

    @Test
    fun searchAndTheAppItself() {
        open(LinkTarget.Search)
        assertEquals(MainTab.SEARCH, tab)
        assertEquals(listOf(HomeRoute), open(LinkTarget.Home))
        assertEquals(MainTab.LIBRARY, tab)
    }
}
