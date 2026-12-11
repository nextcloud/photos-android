/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor's undo and redo (as iOS `EditorView`'s history): every change of the edit is one step. */
class EditorHistoryTest {
    private val start = EditorUiState(loaded = true)

    @Test
    fun everyChangeOfTheEditIsAStep() {
        val turned = start.then { it.rotated(clockwise = true) }
        val warm = turned.then { it.withAdjustment(Adjustment.WARMTH) }.then { it.withValue(0.5) }
        assertEquals(2, warm.history.undo.size)
        assertTrue(warm.canUndo)
        assertFalse(warm.canRedo)
        val undone = warm.undo()
        assertEquals(turned.edits, undone.edits)
        // Only the edit goes back: the chosen tool and slider stay.
        assertEquals(Adjustment.WARMTH, undone.adjustment)
        assertTrue(undone.canRedo)
        val first = undone.undo()
        assertEquals(PhotoEdits(), first.edits)
        assertFalse(first.canUndo)
        assertFalse(first.changed)
        assertEquals(warm.edits, first.redo().redo().edits)
        assertFalse(first.redo().redo().canRedo)
    }

    /** Choosing a tool, a slider or a curve channel is not a step. */
    @Test
    fun choosingIsNotAStep() {
        val state = start.then { it.withTool(EditorTool.CROP) }.then { it.withAdjustment(Adjustment.TINT) }
        assertFalse(state.canUndo)
        assertFalse(state.then { it.withValue(0.0) }.canUndo)
    }

    /** A new change after Undo clears Redo (as iOS). */
    @Test
    fun aNewChangeClearsRedo() {
        val state = start.then { it.flipped() }.undo()
        assertTrue(state.canRedo)
        val other = state.then { it.rotated(clockwise = false) }
        assertFalse(other.canRedo)
        assertEquals(1, other.history.undo.size)
    }

    /** A slider moved, or a frame or curve point dragged, is one step until it is let go. */
    @Test
    fun aDragIsOneStep() {
        var state = start.withAdjustment(Adjustment.EXPOSURE)
        for (value in listOf(0.1, 0.2, 0.3, 0.4)) state = state.then(continuous = true) { it.withValue(value) }
        state = state.endDrag()
        assertEquals(1, state.history.undo.size)
        for (value in listOf(0.5, 0.6)) state = state.then(continuous = true) { it.withValue(value) }
        state = state.endDrag()
        assertEquals(2, state.history.undo.size)
        assertEquals(0.4, state.undo().edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0.0, state.undo().undo().edits[Adjustment.EXPOSURE], 0.0)
        // A crop dragged, then a tap's change: two steps (a tap ends a drag that was not let go).
        val cropped = start.then(continuous = true) { it.withCrop(CropRect(0.1, 0.1, 0.5, 0.5)) }
            .then(continuous = true) { it.withCrop(CropRect(0.2, 0.1, 0.5, 0.5)) }
            .then { it.flipped() }
        assertEquals(2, cropped.history.undo.size)
        assertEquals(CropRect(0.2, 0.1, 0.5, 0.5), cropped.undo().edits.crop)
    }

    /** Removed objects come back with Undo and go again with Redo; the people offered come back with them. */
    @Test
    fun erasedObjects() {
        val person = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.2, 0.3)))
        val dot = RetouchStroke.brush(0.02, listOf(RetouchPoint(0.6, 0.6)))
        val offered = start.withTool(EditorTool.ERASE).then { it.withSuggestions(listOf(person)) }
        assertFalse(offered.canUndo)
        val erased = offered.then { it.erasing() }.then { it.erased(listOf(person)) }.then { it.erased(listOf(dot)) }
        assertEquals(listOf(person, dot), erased.edits.retouch)
        assertTrue(erased.suggestions.isEmpty())
        assertEquals(listOf(person), erased.undo().edits.retouch)
        val none = erased.undo().undo()
        assertTrue(none.edits.retouch.isEmpty())
        assertEquals(listOf(person), none.suggestions)
        assertEquals(listOf(person, dot), none.redo().redo().edits.retouch)
        // Restore All is one step.
        assertEquals(erased.edits.retouch, erased.then { it.restoreAll() }.undo().edits.retouch)
        // Not while a removal is being filled in: it is added when it is done.
        assertFalse(erased.erasing().canUndo)
        assertEquals(erased.edits, erased.erasing().undo().edits)
    }

    /** Masks added, changed and deleted are steps; the chosen mask follows. */
    @Test
    fun masks() {
        val added = start.withTool(EditorTool.MASKS).then { it.addMask(MaskTarget.SKY) }
            .then { it.addMask(MaskTarget.SUBJECT) }
        assertEquals(1, added.selectedMask)
        val deleted = added.then { it.deleteMask() }
        assertEquals(0, deleted.selectedMask)
        val back = deleted.undo()
        assertEquals(2, back.edits.masks.size)
        assertEquals(0, back.selectedMask)
        val inverted = back.then { it.withMaskInverted(true) }
        assertTrue(inverted.edits.masks[0].inverted)
        assertFalse(inverted.undo().edits.masks[0].inverted)
        val none = added.undo().undo()
        assertTrue(none.edits.masks.isEmpty())
        assertNull(none.selectedMask)
        assertEquals(0, none.redo().selectedMask)
    }

    /** A preset's look is one step, with the look it brings (auto-enhance of an iOS preset). */
    @Test
    fun presets() {
        val preset = BuiltInPreset.entries.first().preset
        val applied = start.then { it.withPreset(preset) }
        assertEquals(1, applied.history.undo.size)
        val undone = applied.undo()
        assertEquals(PhotoEdits(), undone.edits)
        assertNull(undone.look)
        assertEquals(applied.look, undone.redo().look)
    }

    /** Paste Edits replaces the look and keeps the photo's turns and removed objects: one step. */
    @Test
    fun pasteEdits() {
        val stroke = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.2, 0.3)))
        val own = start.copy(edits = PhotoEdits(rotation = 1, retouch = listOf(stroke)).with(Adjustment.TINT, 0.2))
        val look = EditRecipe(PhotoEdits(rotation = 3).with(Adjustment.EXPOSURE, 0.7)).look
        val pasted = own.then { it.withLook(look) }
        assertEquals(0.7, pasted.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0.0, pasted.edits[Adjustment.TINT], 0.0)
        assertEquals(1, pasted.edits.rotation)
        assertEquals(listOf(stroke), pasted.edits.retouch)
        assertEquals(own.edits, pasted.undo().edits)
        assertTrue(pasted.canSavePreset)
    }
}
