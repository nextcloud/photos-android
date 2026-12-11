/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.home.MainTab
import com.nextcloud.photos.home.OpenCollection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Where a command palette entry leads (SPEC §7.7), and which places and commands it offers. */
@RunWith(AndroidJUnit4::class)
class OpenPaletteTest {
    private var tab: MainTab? = null
    private var collection: OpenCollection? = null

    private fun open(action: CommandPalette.Action, stack: MutableList<NavKey> = mutableListOf(HomeRoute, MapRoute())) =
        stack.also { it.openPalette(action, onTab = { tab = it }, onCollection = { collection = it }) }

    @Test
    fun namesOpenInCollections() {
        assertEquals(listOf(HomeRoute), open(CommandPalette.Action.OpenAlbum(7)))
        assertEquals(MainTab.COLLECTIONS, tab)
        assertEquals(OpenCollection.Album(7), collection)
        open(CommandPalette.Action.OpenPlace("Lisbon"))
        assertEquals(OpenCollection.MapPhotos(MapSelection.OfPlace("Lisbon")), collection)
        open(CommandPalette.Action.OpenSmartAlbum("s1"))
        assertEquals(OpenCollection.SmartAlbum("s1"), collection)
        open(CommandPalette.Action.Go(PaletteDestination.FAVORITES.name))
        assertEquals(OpenCollection.Filter(TimelineFilter.FAVORITES), collection)
        open(CommandPalette.Action.Go(PaletteDestination.INSIGHTS.name))
        assertEquals(OpenCollection.Insights, collection)
        open(CommandPalette.Action.Go(PaletteDestination.CLEAN_UP.name))
        assertEquals(OpenCollection.CleanUp, collection)
    }

    @Test
    fun aSearchShowsTheSearchTab() {
        open(CommandPalette.Action.Search(emptyList()))
        assertEquals(MainTab.SEARCH, tab)
    }

    @Test
    fun settingsPagesOpenNextToTheSettingsList() {
        assertEquals(
            listOf(HomeRoute, SettingsRoute, StorageRoute),
            open(CommandPalette.Action.Go(PaletteDestination.STORAGE.name)),
        )
        assertEquals(listOf(HomeRoute, UploadsRoute), open(CommandPalette.Action.Go(PaletteDestination.UPLOADS.name)))
    }

    @Test
    fun commandsAreLeftToTheCaller() {
        val stack = mutableListOf<NavKey>(HomeRoute, MapRoute())
        assertEquals(listOf(HomeRoute, MapRoute()), open(CommandPalette.Action.Command("upload"), stack))
    }

    @Test
    fun onlyWhatTheServerOffers() {
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val bare = paletteItems(ServerFeatures(serverVersion = "33.0.0"), backup = false, resources).map { it.id }
        assertFalse("go:people" in bare)
        assertFalse("go:recently_deleted" in bare)
        assertFalse("go:free_up" in bare)
        assertFalse("command:newAlbum" in bare)
        assertTrue("go:library" in bare)
        // From the index: on every server.
        assertTrue("go:insights" in bare)
        assertTrue("go:clean_up" in bare)
        assertTrue("command:upload" in bare)
        val full = ServerFeatures(serverVersion = "33.0.0", recognize = true, trashbin = true, photosDav = true)
        val all = paletteItems(full, backup = true, resources)
        assertTrue(all.any { it.id == "go:recently_deleted" && "trash" in it.keywords })
        assertTrue("command:newAlbum" in all.map { it.id })
        assertTrue("go:free_up" in all.map { it.id })
    }
}
