/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.BandAdjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.ColorMixer
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.CurveChannel
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import com.nextcloud.photos.core.editing.RecipeRenderer
import com.nextcloud.photos.core.editing.SaveProblem
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.Locale

/** The photo editor (SPEC §7.16): its tools on a small test picture, rendered as on a device. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class EditorScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** A landscape picture: a colour gradient over a grey ramp, so colour, tone and turns all show. */
    private fun picture(): Bitmap {
        val bitmap = Bitmap.createBitmap(PICTURE_WIDTH, PICTURE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        paint.shader = LinearGradient(
            0f,
            0f,
            PICTURE_WIDTH.toFloat(),
            0f,
            intArrayOf(0xFFE53935.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, PICTURE_WIDTH.toFloat(), PICTURE_HEIGHT * 2f / 3, paint)
        paint.shader = LinearGradient(
            0f,
            0f,
            PICTURE_WIDTH.toFloat(),
            0f,
            0xFF000000.toInt(),
            0xFFFFFFFF.toInt(),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, PICTURE_HEIGHT * 2f / 3, PICTURE_WIDTH.toFloat(), PICTURE_HEIGHT.toFloat(), paint)
        return bitmap
    }

    private fun show(state: EditorUiState, actions: EditorActions = EditorActions()) {
        Locale.setDefault(Locale.US)
        val source = SourceState.Loaded(picture())
        compose.setContent { PhotosTheme(darkTheme = true) { EditorContent(state, source, actions) } }
    }

    @Test
    fun adjust() {
        var state = EditorUiState(
            loaded = true,
            adjustment = Adjustment.WARMTH,
            edits = PhotoEdits().with(Adjustment.WARMTH, 0.6).with(Adjustment.EXPOSURE, 0.3),
        )
        show(state, EditorActions(onChange = { state = it(state) }))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Contrast").performClick()
        assertEquals(Adjustment.CONTRAST, state.adjustment)
    }

    /** Auto-enhance on (as iOS's toggle at the top of Adjust): the picture is worked out once, before the sliders. */
    @Test
    fun autoEnhance() {
        var state = EditorUiState(loaded = true, edits = PhotoEdits(autoEnhance = true))
        show(state, EditorActions(onChange = { state = it(state) }))
        settle()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Auto-enhance").performClick()
        assertFalse(state.edits.autoEnhance)
    }

    @Test
    fun crop() {
        var state = EditorUiState(
            loaded = true,
            tool = EditorTool.CROP,
            edits = PhotoEdits(straighten = 4.0, crop = CropRect(0.1, 0.15, 0.7, 0.7), aspectLocked = false),
        )
        show(state, EditorActions(onChange = { state = it(state) }))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("Rotate Right").performClick()
        assertEquals(1, state.edits.rotation)
    }

    /** The edit as it is shown elsewhere: turned and cropped, in the Adjust tool. */
    @Test
    fun turnedAndCropped() {
        show(
            EditorUiState(
                loaded = true,
                edits = PhotoEdits(rotation = 1, crop = CropRect(0.0, 0.2, 1.0, 0.6)).with(Adjustment.SATURATION, 0.0),
            ),
        )
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun newerFormat() {
        show(EditorUiState(loaded = true, newerFormat = 3))
        compose.onNodeWithText(
            "This photo was edited with a newer version of Nextcloud Photos. Saving replaces that edit.",
        ).assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun filters() {
        var state =
            EditorUiState(loaded = true, tool = EditorTool.FILTERS, edits = PhotoEdits(filter = PhotoFilter.MONO))
        show(state, EditorActions(onChange = { state = it(state) }))
        awaitThumbnails(PhotoFilter.entries.size)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Noir").performScrollTo().performClick()
        assertEquals(PhotoFilter.NOIR, state.edits.filter)
    }

    @Test
    fun presets() {
        var state = EditorUiState(
            loaded = true,
            tool = EditorTool.PRESETS,
            edits = PhotoEdits().with(Adjustment.VIGNETTE, 1.0),
            userPresets = listOf(
                EditPreset("A1", "Evening", BuiltInPreset.WARM.recipe, Instant.parse("2026-12-01T10:00:00Z")),
            ),
        )
        show(state, EditorActions(onChange = { state = it(state) }))
        awaitThumbnails(state.presets.size)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Matte").performScrollTo().performClick()
        assertEquals(0.9, state.edits[Adjustment.SATURATION], 0.0)
        // The vignette was part of the look the preset replaced.
        assertEquals(0.0, state.edits[Adjustment.VIGNETTE], 0.0)
    }

    @Test
    fun curves() {
        val state = EditorUiState(
            loaded = true,
            tool = EditorTool.CURVES,
            curveChannel = CurveChannel.RGB,
            edits = PhotoEdits(curves = BuiltInPreset.VIVID.recipe.edits.curves),
        )
        show(state)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun color() {
        val state = EditorUiState(
            loaded = true,
            tool = EditorTool.COLOR,
            colorBand = ColorBand.BLUE,
            edits = PhotoEdits(
                colorMixer = ColorMixer().with(ColorBand.BLUE, BandAdjustment(hue = -0.4, saturation = 0.6)),
            ),
        )
        show(state)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The Erase tool with a removal: the brush, Restore All, the offered people and the hint. */
    @Test
    fun erase() {
        val stroke = RetouchStroke.brush(0.08, listOf(RetouchPoint(0.3, 0.4), RetouchPoint(0.45, 0.45)))
        val edits = PhotoEdits(retouch = listOf(stroke))
        // Filled once before, as the tool does before it adds a stroke.
        RecipeRenderer.renderRetouch(picture(), edits)
        val state = EditorUiState(
            loaded = true,
            tool = EditorTool.ERASE,
            edits = edits,
            erase = EraseState(suggestions = listOf(person(0.7), person(0.8)), lookedForSuggestions = true),
        )
        show(state)
        settle()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** A person in the background offered for removal (not yet erased). */
    private fun person(x: Double) = RetouchStroke.brush(0.03, listOf(RetouchPoint(x, 0.3)))

    /** Without object picking (F-Droid), a tap erases a dot of the brush's size. */
    @Test
    fun aTapErasesADot() {
        var state = EditorUiState(loaded = true, tool = EditorTool.ERASE)
        show(state, EditorActions(onChange = { state = it(state) }))
        compose.onNodeWithText("Brush over what you want to erase.").assertExists()
        compose.onNodeWithTag(ERASE_CANVAS_TAG).performTouchInput { click(center) }
        compose.waitUntil(MASK_WAIT) { state.edits.retouch.isNotEmpty() }
        val dot = state.edits.retouch.single() as RetouchStroke.Brush
        assertEquals(EraseTool.DEFAULT_BRUSH, dot.radius, 0.0)
        assertEquals(1, dot.points.size)
        assertEquals(0.5, dot.points[0].x, 0.02)
    }

    /** Lets the pictures made off the main thread arrive. */
    private fun settle() {
        repeat(SETTLE_ROUNDS) {
            compose.waitForIdle()
            Thread.sleep(SETTLE_MILLIS)
        }
        compose.waitForIdle()
    }

    /** The Masks tool: the chosen mask (the sky) tinted on the picture, its Invert, sliders and Delete. */
    @Test
    fun masks() {
        var state = EditorUiState(
            loaded = true,
            tool = EditorTool.MASKS,
            edits = PhotoEdits(masks = BuiltInPreset.DRAMATIC_SKY.recipe.edits.masks),
            selectedMask = 0,
        )
        show(state, EditorActions(onChange = { state = it(state) }))
        compose.waitUntil(MASK_WAIT) {
            compose.onAllNodesWithTag(MASK_TINT_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Contrast").performClick()
        assertEquals(Adjustment.CONTRAST, state.maskAdjustment)
        compose.onNodeWithText("Delete Mask").performClick()
        assertTrue(state.edits.masks.isEmpty())
    }

    /** A mask this device cannot find (no subject segmentation in this build) says so. */
    @Test
    fun maskNotAvailable() {
        val state = EditorUiState(
            loaded = true,
            tool = EditorTool.MASKS,
            edits = PhotoEdits(masks = BuiltInPreset.PORTRAIT.recipe.edits.masks),
            selectedMask = 1,
            maskTargets = setOf(MaskTarget.SKY),
        )
        show(state)
        compose.waitUntil(MASK_WAIT) {
            compose.onAllNodesWithText("This device", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Without masks: the hint; Add Mask offers the kinds this device finds. */
    @Test
    fun noMasks() {
        var state = EditorUiState(loaded = true, tool = EditorTool.MASKS, maskTargets = setOf(MaskTarget.SKY))
        show(state, EditorActions(onChange = { state = it(state) }))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Add Mask").performClick()
        // Only the sky in a build without subject segmentation.
        compose.onNodeWithText("Subject").assertDoesNotExist()
        compose.onNodeWithText("Sky").performClick()
        assertEquals(MaskTarget.SKY, state.mask?.target)
    }

    /** Leaving with changes asks first; Keep Editing stays, Discard Changes leaves. */
    @Test
    fun cancelAsksToDiscardChanges() {
        var cancelled = false
        show(
            EditorUiState(loaded = true, edits = PhotoEdits().with(Adjustment.EXPOSURE, 0.5)),
            EditorActions(onCancel = { cancelled = true }),
        )
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNodeWithText("Keep Editing").performClick()
        assertFalse(cancelled)
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onNodeWithText("Discard Changes").performClick()
        assertTrue(cancelled)
    }

    /** The file entries of the menu (as iOS's More menu); Overwrite Original asks first (no screenshot: ripples). */
    @Test
    fun fileMenu() {
        var overwritten = false
        var copied = false
        show(
            EditorUiState(
                loaded = true,
                item = item,
                edits = PhotoEdits().with(Adjustment.EXPOSURE, 0.5),
                overwriteProblem = null,
                keptOriginal = true,
            ),
            EditorActions(onOverwrite = { overwritten = true }, onSaveCopy = { copied = true }),
        )
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Apply Edits to the File").assertExists()
        compose.onNodeWithText("Restore Original…").assertExists()
        compose.onNodeWithText("Overwrite Original…").performClick()
        compose.onNodeWithText("Overwrite the original?").assertExists()
        compose.onNodeWithText("Overwrite Original").performClick()
        assertTrue(overwritten)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Save as Copy").performClick()
        assertTrue(copied)
    }

    /** Copy Edits and, once a look was copied, Paste Edits in the menu (as iOS's More menu). */
    @Test
    fun copyAndPasteEdits() {
        var copiedEdits = false
        var pastedEdits = false
        show(
            EditorUiState(
                loaded = true,
                item = item,
                edits = PhotoEdits().with(Adjustment.EXPOSURE, 0.5),
                copiedLook = EditRecipe(PhotoEdits().with(Adjustment.WARMTH, 0.3)).look,
            ),
            EditorActions(onCopyEdits = { copiedEdits = true }, onPasteEdits = { pastedEdits = true }),
        )
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Copy Edits").performClick()
        assertTrue(copiedEdits)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Paste Edits").performClick()
        assertTrue(pastedEdits)
    }

    /** A HEIC or a shared file is not written back: only Save as Copy. */
    @Test
    fun fileMenuWithoutOverwrite() {
        show(
            EditorUiState(
                loaded = true,
                item = item,
                edits = PhotoEdits().with(Adjustment.EXPOSURE, 0.5),
                overwriteProblem = SaveProblem.UNSUPPORTED_FORMAT,
            ),
        )
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Save as Copy").assertExists()
        compose.onNodeWithText("Overwrite Original…").assertDoesNotExist()
        compose.onNodeWithText("Apply Edits to the File").assertDoesNotExist()
    }

    @Test
    fun aFailedSaveIsExplained() {
        show(EditorUiState(loaded = true, item = item, problem = SaveProblem.VERSIONS_UNAVAILABLE))
        compose.onNode(isDialog()).captureRoboImage()
    }

    /** Undo and Redo in the top bar (as iOS's toolbar), each a step of the edit. */
    @Test
    fun undoAndRedo() {
        Locale.setDefault(Locale.US)
        var state by mutableStateOf(
            EditorUiState(loaded = true, item = item, adjustment = Adjustment.EXPOSURE)
                .then { it.withValue(0.5) }
                .then { it.withAdjustment(Adjustment.WARMTH).withValue(0.6) },
        )
        val actions = EditorActions(
            onChange = { state = state.then(change = it) },
            onUndo = { state = state.undo() },
            onRedo = { state = state.redo() },
        )
        val source = SourceState.Loaded(picture())
        compose.setContent { PhotosTheme(darkTheme = true) { EditorContent(state, source, actions) } }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("Undo").performClick()
        assertEquals(0.0, state.edits[Adjustment.WARMTH], 0.0)
        assertEquals(0.5, state.edits[Adjustment.EXPOSURE], 0.0)
        compose.onNodeWithContentDescription("Redo").performClick()
        assertEquals(0.6, state.edits[Adjustment.WARMTH], 0.0)
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
    }

    @Test
    fun cancelWithoutChangesLeavesAtOnce() {
        var cancelled = false
        show(EditorUiState(loaded = true), EditorActions(onCancel = { cancelled = true }))
        compose.onNodeWithContentDescription("Cancel").performClick()
        assertTrue(cancelled)
    }

    private val item = MediaItem(
        fileId = 1,
        path = "/Photos/IMG_1.JPG",
        name = "IMG_1.JPG",
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE,
        size = 1000,
        etag = "e1",
        modifiedTime = 0,
        uploadTime = null,
        captureTime = 0,
        width = 320,
        height = 240,
        latitude = null,
        longitude = null,
        place = null,
        placeCountry = null,
        favorite = false,
        permissions = "RGDNVW",
        mountType = null,
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )

    /** The small pictures are made off the main thread. */
    private fun awaitThumbnails(count: Int) {
        compose.waitUntil(THUMBNAIL_WAIT) {
            compose.onAllNodesWithTag(THUMBNAIL_TAG, useUnmergedTree = true).fetchSemanticsNodes().size >= count
        }
    }

    private companion object {
        const val THUMBNAIL_WAIT = 10_000L
        const val MASK_WAIT = 10_000L
        const val SETTLE_ROUNDS = 10
        const val SETTLE_MILLIS = 50L
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 240
    }
}
