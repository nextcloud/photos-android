/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import androidx.compose.ui.geometry.Offset
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import com.nextcloud.photos.core.editing.PictureObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Erase tool's rules (SPEC §7.16, as iOS `RemoveToolModel` and `RetouchSelection`), without a screen. */
class EraseToolTest {
    private val brush = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.5, 0.5)))

    @Test
    fun peopleMuchSmallerThanTheSubjectAreTheBackground() {
        assertEquals(listOf(1, 3), EraseTool.backgroundShares(listOf(0.3, 0.02, 0.1, 0.05)))
        assertTrue(EraseTool.backgroundShares(listOf(0.3)).isEmpty())
        assertTrue(EraseTool.backgroundShares(listOf(0.01, 0.001)).isEmpty())
    }

    /** Brushed points are mapped onto the original; points closer than a tenth of the brush are left out. */
    @Test
    fun brushedPointsLieOnTheOriginal() {
        val points = (0..100).map { Offset(0.2f + it * 0.004f, 0.5f) }
        val stroke = EraseTool.brush(points, 0.05, PhotoEdits(), 400, 300) as RetouchStroke.Brush
        // 0.4 of 400 px in steps of 1.6 px, kept every 1.5 px (a tenth of 0.05 × 300): every point.
        assertEquals(points.size, stroke.points.size)
        val sparse = EraseTool.brush(points, 0.5, PhotoEdits(), 400, 300) as RetouchStroke.Brush
        assertTrue(sparse.points.size < points.size / 5)
        assertEquals(0.6, sparse.points.last().x, 1e-4)
        // A turned picture: its top left is the original's bottom left.
        val turned = EraseTool.brush(listOf(Offset(0f, 0f)), 0.05, PhotoEdits(rotation = 1), 400, 300)
        assertEquals(RetouchStroke.brush(0.05, listOf(RetouchPoint(0.0, 1.0))), turned)
        assertNull(EraseTool.brush(listOf(Offset(-1f, -1f)), 0.05, PhotoEdits(), 400, 300))
    }

    @Test
    fun aTapPicksTheObjectUnderIt() {
        fun square(left: Int, person: Boolean) = PictureObject(
            ByteArray(100 * 100) { if (it % 100 in left until left + 20 && it / 100 in 40 until 60) -1 else 0 },
            100,
            100,
            person,
        )
        val objects = listOf(square(10, person = false), square(60, person = true))
        val picked = EraseTool.objectAt(objects, RetouchPoint(0.7, 0.5)) as RetouchStroke.Area
        assertEquals(0.6, picked.cellBounds!!.left, 0.01)
        assertNull(EraseTool.objectAt(objects, RetouchPoint(0.45, 0.1)))
        assertNull(EraseTool.objectAt(emptyList(), RetouchPoint(0.5, 0.5)))
    }

    @Test
    fun theStateFollowsTheTool() {
        val state = EditorUiState(loaded = true, tool = EditorTool.ERASE)
        assertEquals(EditorTool.ERASE, EditorTool.entries[2])
        val working = state.erasing()
        assertTrue(working.erase.working)
        val nothing = working.nothingToPick()
        assertTrue(nothing.erase.nothingToPick)
        assertFalse(nothing.erase.working)
        val offered = state.withSuggestions(listOf(brush))
        assertTrue(offered.erase.lookedForSuggestions)
        val erased = offered.erasing().erased(listOf(brush))
        assertEquals(listOf(brush), erased.edits.retouch)
        assertTrue(erased.erase.suggestions.isEmpty())
        assertTrue(erased.changed)
        assertEquals(2, erased.recipe(java.time.Instant.EPOCH).requiredVersion)
        val restored = erased.restoreAll()
        assertTrue(restored.edits.retouch.isEmpty())
        assertFalse(restored.changed)
        assertEquals(EraseTool.BRUSH_SIZES.endInclusive, state.withBrushSize(1.0).brushSize, 0.0)
        // Reset of the crop keeps the removals.
        assertEquals(listOf(brush), erased.rotated(true).resetGeometry().edits.retouch)
    }
}
