/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.ui.CullingUiState
import com.nextcloud.photos.core.ui.HardwareKeys
import com.nextcloud.photos.core.ui.KeyPress
import com.nextcloud.photos.core.ui.LocalHardwareKeys
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Hardware keys in the Library (SPEC §6.6), sent the way the activity sends them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryKeysTest {
    @get:Rule
    val compose = createComposeRule()

    private val keys = HardwareKeys()
    private var state by mutableStateOf(
        LibraryUiState(
            items = KeyboardTestData.items,
            columns = 3,
            loaded = true,
            sync = SyncStatus(lastSuccess = 1),
        ),
    )
    private val opened = mutableListOf<Long>()
    private val calls = mutableListOf<String>()

    @Before
    fun setUp() {
        compose.setContent {
            CompositionLocalProvider(LocalHardwareKeys provides keys) {
                PhotosTheme {
                    LibraryScreen(
                        state = state,
                        images = TileImageLoader.None,
                        onFilter = {},
                        onColumns = { state = state.copy(columns = it) },
                        onRefresh = {},
                        onOpenPhoto = { opened += it },
                        onZoom = { state = state.copy(zoom = it) },
                        selection = SelectionActions(
                            onChange = { state = state.copy(selection = it) },
                            onClear = { state = state.copy(selection = emptySet()) },
                            onFavorite = { calls += "favorite ${state.selection}" },
                            onDelete = { calls += "delete ${state.selection}" },
                            culling = GridCulling(
                                state = CullingUiState(available = true),
                                onApply = { command, ids -> calls += "$command $ids" },
                                onUndo = { calls.add("undo rating") },
                            ),
                        ),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun press(keyCode: Int, ctrl: Boolean = false, shift: Boolean = false): Boolean {
        var handled = false
        compose.runOnIdle { handled = keys.onKey(KeyPress(keyCode, ctrl = ctrl, shift = shift)) }
        compose.waitForIdle()
        return handled
    }

    @Test
    fun ratingKeysRateThePhotoUnderTheCursorAndMoveOn() {
        assertFalse(press(KeyEvent.KEYCODE_3)) // no cursor, no selection
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(press(KeyEvent.KEYCODE_3))
        // Auto-advance: the next key is about the next photo.
        assertTrue(press(KeyEvent.KEYCODE_P))
        assertTrue(press(KeyEvent.KEYCODE_X, shift = true))
        assertEquals(
            listOf("${CullingCommand.Rate(3)} [1]", "${CullingCommand.Flag(CullingFlag.PICK)} [2]"),
            calls.take(2),
        )
        assertEquals("${CullingCommand.Flag(CullingFlag.REJECT)} [3]", calls[2])
        // A selection of several is rated as a whole and stays.
        press(KeyEvent.KEYCODE_A, ctrl = true)
        assertTrue(press(KeyEvent.KEYCODE_0))
        assertEquals("${CullingCommand.Rate(0)} ${(1L..7L).toList()}", calls.last())
        assertEquals((1L..7L).toSet(), state.selection)
        // Ctrl+Z undoes the rating when no delete waits for Undo.
        assertTrue(press(KeyEvent.KEYCODE_Z, ctrl = true))
        assertEquals("undo rating", calls.last())
    }

    @Test
    fun arrowsMoveTheCursorAndEnterOpens() {
        assertTrue(press(KeyEvent.KEYCODE_DPAD_RIGHT)) // shows the cursor on the first photo
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_ENTER)
        assertEquals(listOf(5L), opened)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_SPACE)
        assertEquals(listOf(5L, 7L), opened)
    }

    @Test
    fun shiftWithArrowsSelectsAndEscapeEndsTheSelection() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, shift = true)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, shift = true)
        assertEquals(setOf(1L, 2L, 3L), state.selection)
        assertTrue(press(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(emptySet<Long>(), state.selection)
        assertTrue(press(KeyEvent.KEYCODE_ESCAPE)) // hides the cursor
        assertFalse(press(KeyEvent.KEYCODE_ESCAPE)) // nothing left: back goes on to the app
    }

    @Test
    fun ctrlASelectsAllAndDeleteDeletesTheSelection() {
        assertTrue(press(KeyEvent.KEYCODE_A, ctrl = true))
        assertEquals((1L..7L).toSet(), state.selection)
        assertTrue(press(KeyEvent.KEYCODE_FORWARD_DEL))
        assertEquals(listOf("delete ${(1L..7L).toSet()}"), calls)
    }

    @Test
    fun favouriteActsOnThePhotoUnderTheCursorWithoutASelection() {
        assertFalse(press(KeyEvent.KEYCODE_F)) // no cursor, no selection
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(press(KeyEvent.KEYCODE_F))
        assertEquals(listOf("favorite [2]"), calls)
    }

    @Test
    fun ctrlPlusAndMinusMoveAlongTheZoomLadder() {
        assertFalse(press(KeyEvent.KEYCODE_EQUALS, ctrl = true)) // 3 columns: the largest photos
        assertTrue(press(KeyEvent.KEYCODE_MINUS, ctrl = true))
        assertEquals(4, state.columns)
        compose.runOnIdle { state = state.copy(columns = 9) }
        assertTrue(press(KeyEvent.KEYCODE_MINUS, ctrl = true))
        assertEquals(LibraryZoomLevel.DAYS, state.zoom)
        assertTrue(press(KeyEvent.KEYCODE_EQUALS, ctrl = true, shift = true))
        assertEquals(LibraryZoomLevel.ALL, state.zoom)
        // The default column count: the grid was at its densest step before.
        assertEquals(LibraryUiState.DEFAULT_COLUMNS, state.columns)
    }

    @Test
    fun ctrlAndTheScrollWheelZoomToo() {
        compose.runOnIdle { keys.onZoomScroll(-1f) }
        compose.waitForIdle()
        assertEquals(4, state.columns)
    }

    @Test
    fun arrowsDoNothingOnTheCards() {
        compose.runOnIdle { state = state.copy(zoom = LibraryZoomLevel.YEARS) }
        assertFalse(press(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse(press(KeyEvent.KEYCODE_A, ctrl = true))
    }

    @Test
    fun theShortcutListNamesTheLibrarysKeys() {
        val group = keys.groups().single()
        assertEquals("Library", group.title)
        val labels = group.shortcuts.map { it.label }
        assertTrue(labels.containsAll(listOf("Select all", "Zoom in", "Zoom out", "Delete", "Undo")))
    }
}
