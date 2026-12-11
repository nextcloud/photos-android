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
import com.nextcloud.photos.core.domain.editing.BandAdjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.CurveChannel
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import com.nextcloud.photos.core.domain.editing.ToneCurve
import com.nextcloud.photos.core.editing.SaveProblem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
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

    @Test
    fun filtersCurvesAndColours() {
        val state = EditorUiState(loaded = true)
            .withFilter(PhotoFilter.NOIR)
            .withCurveChannel(CurveChannel.BLUE)
            .withCurve(ToneCurve.of(0.0 to 0.1, 1.0 to 1.0))
            .withColorBand(ColorBand.GREEN)
            .withBand(BandAdjustment(hue = 2.0))
        assertEquals(PhotoFilter.NOIR, state.edits.filter)
        assertFalse(state.edits.curves.blue.isIdentity)
        assertTrue(state.edits.curves.rgb.isIdentity)
        assertEquals(1.0, state.edits.colorMixer[ColorBand.GREEN].hue, 0.0)
        assertTrue(state.changed)
        val reset = state.resetCurve().resetColors().withFilter(PhotoFilter.NONE)
        assertFalse(reset.changed)
        val json = Json.parseToJsonElement(state.recipe(now).encode()).jsonObject
        assertEquals(JsonPrimitive("noir"), json["filter"])
        assertEquals(JsonPrimitive(2), json["version"])
    }

    /** A preset replaces the look and keeps the crop and turns (as iOS `apply(look:)`); its masks come with it. */
    @Test
    fun aPresetReplacesTheLook() {
        val user = EditPreset(
            id = "A1",
            name = "Sky",
            recipe = EditRecipe.decodeOrNull(
                """{ "format": "nextcloud-photos-edit", "version": 2, "adjustments": { "warmth": 0.3 },
                    "masks": [ { "target": "sky", "adjustments": { "exposure": -0.4 } } ] }""",
            )!!,
            updatedAt = now,
        )
        val start = EditorUiState(loaded = true).rotated(clockwise = true).withAdjustment(Adjustment.EXPOSURE)
            .withValue(1.0)
        val state = start.withPreset(user)
        assertEquals(1, state.edits.rotation)
        assertEquals(0.0, state.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0.3, state.edits[Adjustment.WARMTH], 0.0)
        assertTrue(state.changed)
        val json = Json.parseToJsonElement(state.recipe(now).encode()).jsonObject
        assertTrue("masks" in json)
        assertEquals(0, state.selectedMask)
        // Every built-in preset where the device finds the sky and subjects; the user's follow the built-in ones.
        val offered = state.copy(userPresets = listOf(user)).presets
        assertEquals(BuiltInPreset.entries.size + 1, offered.size)
        assertEquals("A1", offered.last().id)
        // Without subjects (F-Droid) Portrait Pop is not offered; Dramatic Sky is.
        val fdroid = state.copy(maskTargets = setOf(MaskTarget.SKY)).presets.mapNotNull { it.builtIn }
        assertFalse(BuiltInPreset.PORTRAIT in fdroid)
        assertTrue(BuiltInPreset.DRAMATIC_SKY in fdroid)
        assertTrue(state.canSavePreset)
        assertFalse(EditorUiState().rotated(clockwise = true).canSavePreset)
    }

    /** The Masks tool (as iOS `MasksPanel`): add, choose, adjust, invert and delete masks. */
    @Test
    fun masks() {
        var state = EditorUiState(loaded = true, tool = EditorTool.MASKS)
        assertNull(state.mask)
        state = state.addMask(MaskTarget.SKY)
        assertEquals(0, state.selectedMask)
        assertEquals(1.15, state.mask!![Adjustment.SATURATION], 0.0)
        assertTrue(state.changed)
        state = state.addMask(MaskTarget.SUBJECT).withMaskAdjustment(Adjustment.WARMTH).withMaskValue(0.5)
        assertEquals(1, state.selectedMask)
        assertEquals(0.5, state.edits.masks[1][Adjustment.WARMTH], 0.0)
        assertEquals(0.2, state.edits.masks[1][Adjustment.EXPOSURE], 0.0)
        state = state.withMaskInverted(true)
        assertTrue(state.edits.masks[1].inverted)
        assertFalse(state.edits.masks[0].inverted)
        // At most eight.
        var full = state
        repeat(10) { full = full.addMask(MaskTarget.PEOPLE) }
        assertEquals(8, full.edits.masks.size)
        assertFalse(full.canAddMask)
        // Deleting chooses the one before when the last goes.
        state = state.deleteMask()
        assertEquals(listOf(MaskTarget.SKY), state.edits.masks.map { it.target })
        assertEquals(0, state.selectedMask)
        state = state.deleteMask()
        assertNull(state.selectedMask)
        assertFalse(state.changed)
        // A mask the user set back to unchanged is no mask in the recipe.
        val unchanged = EditorUiState(loaded = true).addMask(MaskTarget.SKY).withMaskAdjustment(Adjustment.SATURATION)
            .withMaskValue(1.0)
        assertTrue(unchanged.recipe(now).isIdentity)
        val json = Json.parseToJsonElement(
            EditorUiState(loaded = true).addMask(MaskTarget.PEOPLE).withMaskInverted(true).recipe(now).encode(),
        ).jsonObject
        assertEquals(JsonPrimitive("people"), json["masks"]!!.jsonArray[0].jsonObject["target"])
    }

    /** With "Apply Edits to the File" on, Done writes the file only where it can and when something changed. */
    @Test
    fun applyToFile() {
        val edited = EditorUiState(loaded = true, applyToFile = true, overwriteProblem = null)
            .withAdjustment(Adjustment.EXPOSURE).withValue(0.5)
        assertTrue(edited.writesFile)
        assertFalse(edited.copy(applyToFile = false).writesFile)
        assertFalse(edited.copy(overwriteProblem = SaveProblem.UNSUPPORTED_FORMAT).writesFile)
        assertFalse(edited.withValue(0.0).writesFile)
    }
}
