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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** The photo editor (SPEC §7.16): its two tools on a small test picture, rendered as on a device. */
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
        compose.onNodeWithText("Contrast").performClick()
        assertEquals(Adjustment.CONTRAST, state.adjustment)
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
    }

    @Test
    fun newerFormat() {
        show(EditorUiState(loaded = true, newerFormat = 3))
        compose.onNodeWithText(
            "This photo was edited with a newer version of Nextcloud Photos. Saving replaces that edit.",
        ).assertExists()
        compose.onRoot().captureRoboImage()
    }

    private companion object {
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 240
    }
}
