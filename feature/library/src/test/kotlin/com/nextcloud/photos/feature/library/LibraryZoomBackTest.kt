/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Back steps out of the zoom levels: Days to Months to Years; from Years and All Photos it leaves (SPEC §6.4). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryZoomBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(
        LibraryUiState(items = KeyboardTestData.items, columns = 3, loaded = true, sync = SyncStatus(lastSuccess = 1)),
    )

    private fun show(level: LibraryZoomLevel) {
        state = state.copy(zoom = level)
        compose.setContent {
            PhotosTheme {
                LibraryScreen(
                    state = state,
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = { state = state.copy(columns = it) },
                    onRefresh = {},
                    onOpenPhoto = {},
                    onZoom = { state = state.copy(zoom = it) },
                    selection = SelectionActions(
                        onChange = { state = state.copy(selection = it) },
                        onClear = { state = state.copy(selection = emptySet()) },
                    ),
                )
            }
        }
        compose.waitForIdle()
    }

    /** Presses back; true when the Library handled it, false when it would leave the screen. */
    private fun back(): Boolean {
        val dispatcher = compose.activity.onBackPressedDispatcher
        val handled = compose.runOnUiThread { dispatcher.hasEnabledCallbacks() }
        if (handled) compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.waitForIdle()
        return handled
    }

    @Test
    fun backFromDaysShowsMonthsThenYearsThenLeaves() {
        show(LibraryZoomLevel.DAYS)
        assertTrue(back())
        assertEquals(LibraryZoomLevel.MONTHS, state.zoom)
        assertTrue(back())
        assertEquals(LibraryZoomLevel.YEARS, state.zoom)
        assertFalse("back from Years leaves the app", back())
        assertEquals(LibraryZoomLevel.YEARS, state.zoom)
    }

    @Test
    fun backFromAllPhotosLeaves() {
        show(LibraryZoomLevel.ALL)
        assertFalse(back())
        assertEquals(LibraryZoomLevel.ALL, state.zoom)
    }

    @Test
    fun backEndsASelectionBeforeItChangesTheLevel() {
        show(LibraryZoomLevel.DAYS)
        compose.runOnIdle { state = state.copy(selection = setOf(1L)) }
        compose.waitForIdle()
        assertTrue(back())
        assertEquals(emptySet<Long>(), state.selection)
        assertEquals(LibraryZoomLevel.DAYS, state.zoom)
    }
}
