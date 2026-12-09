/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The editor's rules (SPEC §7.16, as iOS `EditorView`), without a screen. */
class EditorUiStateTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")

    @Test
    fun slidersChangeTheChosenAdjustment() {
        val state = EditorUiState(loaded = true).withAdjustment(Adjustment.WARMTH).withValue(0.4)
        assertEquals(0.4, state.edits[Adjustment.WARMTH], 0.0)
        assertTrue(state.changed)
        assertFalse(state.withValue(0.0).changed)
        assertFalse(state.resetAdjustments().changed)
    }

    /** A preset crops the largest centred area of its ratio and locks it; Freeform unlocks and keeps the area. */
    @Test
    fun aspectPresets() {
        val square = EditorUiState().withAspect(CropAspect.SQUARE, 400.0, 300.0)
        assertEquals(CropRect(0.125, 0.0, 0.75, 1.0), square.edits.crop)
        assertTrue(square.edits.aspectLocked)
        val free = square.withAspect(CropAspect.FREE, 400.0, 300.0)
        assertEquals(square.edits.crop, free.edits.crop)
        assertFalse(free.edits.aspectLocked)
        val original = free.withAspect(CropAspect.ORIGINAL, 400.0, 300.0)
        assertNull(original.edits.crop)
        assertFalse(original.changed)
    }

    @Test
    fun geometry() {
        val state = EditorUiState().rotated(clockwise = false).flipped().withStraighten(60.0)
        assertEquals(3, state.edits.rotation)
        assertTrue(state.edits.flipped)
        assertEquals(PhotoEdits.MAX_STRAIGHTEN, state.edits.straighten, 0.0)
        val reset = state.withValue(0.5).resetGeometry()
        assertFalse(reset.edits.changesGeometry)
        assertEquals(0.5, reset.edits[Adjustment.EXPOSURE], 0.0)
        assertNull(EditorUiState().withCrop(CropRect.FULL).edits.crop)
    }

    /** What the iOS app wrote beyond this app's tools stays in the recipe that is saved. */
    @Test
    fun savingKeepsTheRestOfTheRecipe() {
        val ios = EditRecipe.decodeOrNull(
            """{"format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T10:00:00Z",
               "adjustments": {"exposure": 0.4, "sharpness": 0.5},
               "curves": {"rgb": [[0, 0], [0.5, 0.6], [1, 1]]}, "filter": "mono"}""",
        )!!
        val state = EditorUiState(loaded = true, saved = ios, edits = ios.edits).rotated(clockwise = true)
        val json = Json.parseToJsonElement(state.recipe(now).encode()).jsonObject
        assertEquals(JsonPrimitive(2), json["version"])
        assertEquals(JsonPrimitive("2026-12-09T12:00:00Z"), json["updatedAt"])
        assertEquals(JsonPrimitive("mono"), json["filter"])
        assertTrue(json.containsKey("curves"))
        val adjustments = json["adjustments"]!!.jsonObject
        assertEquals(JsonPrimitive(0.5), adjustments["sharpness"])
        assertEquals(JsonPrimitive(0.4), adjustments["exposure"])
        assertEquals(JsonPrimitive(1), json["geometry"]!!.jsonObject["rotation"])
    }

    @Test
    fun revertIsOfferedForAStoredOrNewEdit() {
        assertFalse(EditorUiState(loaded = true).canRevert)
        assertTrue(EditorUiState(loaded = true).withValue(0.2).canRevert)
        assertTrue(EditorUiState(loaded = true, saved = EditRecipe(PhotoEdits(rotation = 1))).canRevert)
        assertTrue(EditorUiState(loaded = true, newerFormat = 3).canRevert)
    }

    /** Touches on the crop frame: corners first, then edges, else the whole frame moves. */
    @Test
    fun cropFrameHandles() {
        val crop = CropRect(0.1, 0.1, 0.8, 0.8)
        val size = Size(1000f, 500f)
        val slop = 20f
        assertEquals(CropRect.Handle.TOP_LEFT, hit(crop, Offset(105f, 55f), size, slop))
        assertEquals(CropRect.Handle.BOTTOM_RIGHT, hit(crop, Offset(895f, 445f), size, slop))
        assertEquals(CropRect.Handle.TOP, hit(crop, Offset(500f, 45f), size, slop))
        assertEquals(CropRect.Handle.RIGHT, hit(crop, Offset(905f, 250f), size, slop))
        assertEquals(CropRect.Handle.MOVE, hit(crop, Offset(500f, 250f), size, slop))
    }
}
