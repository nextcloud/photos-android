/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The command palette acts on the selection of the screen on top (SPEC §7.7). */
@RunWith(AndroidJUnit4::class)
class PaletteSelectionsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun selection(count: Int) = PaletteSelection(count, emptyMap())

    @Test
    fun theScreenOnTopWithASelection() {
        val selections = PaletteSelections()
        assertNull(selections.current())
        val grid = selection(2)
        val removeGrid = selections.add { grid }
        assertEquals(grid, selections.current())
        val viewer = selection(1)
        val removeViewer = selections.add { viewer }
        assertEquals(viewer, selections.current())
        removeViewer()
        assertEquals(grid, selections.current())
        removeGrid()
        assertNull(selections.current())
        // A grid without selected photos has none.
        selections.add { selection(0) }
        assertNull(selections.current())
    }

    @Test
    fun aCoveredScreenTellsNothing() {
        val selections = PaletteSelections()
        val grid = selection(3)
        var covered by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalPaletteSelections provides selections, LocalCovered provides covered) {
                ProvidePaletteSelection { grid }
            }
        }
        compose.runOnIdle { assertEquals(grid, selections.current()) }
        covered = true
        compose.runOnIdle { assertNull(selections.current()) }
    }
}
