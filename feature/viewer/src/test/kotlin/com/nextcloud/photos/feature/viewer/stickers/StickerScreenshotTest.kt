/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.editing.PictureObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Making a sticker (SPEC §8): the cut-out, each style, and when the device cannot lift subjects. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class StickerScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val size = 200

    /** An orange disc on a blue picture, and its mask as the segmentation would give it. */
    private val picture: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.rgb(40, 90, 160))
        canvas.drawCircle(100f, 110f, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(240, 140, 40) })
    }

    private val disc = PictureObject(
        ByteArray(size * size) { index ->
            val x = index % size - 100
            val y = index / size - 110
            if (x * x + y * y <= 60 * 60) 255.toByte() else 0
        },
        size,
        size,
        person = false,
    )

    @Test
    fun theSubjectIsCutOutAndCropped() {
        val cut = StickerMaker.lift(picture, listOf(disc))
        assertNotNull(cut)
        assertEquals(121, cut!!.width)
        assertTrue(Color.alpha(cut.getPixel(0, 0)) == 0)
        assertTrue(Color.alpha(cut.getPixel(60, 60)) == 255)
    }

    private fun capture(style: StickerStyle) {
        val sticker = StickerMaker.styled(StickerMaker.lift(picture, listOf(disc))!!, style)
        compose.setContent {
            PhotosTheme { StickerScreen(StickerUiState(StickerProgress.READY, style, sticker), StickerActions()) }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun outline() = capture(StickerStyle.OUTLINE)

    @Test
    fun shadow() = capture(StickerStyle.SHADOW)

    @Test
    fun comic() = capture(StickerStyle.COMIC)

    @Test
    fun unavailableWithoutPlayServices() {
        compose.setContent {
            PhotosTheme { StickerScreen(StickerUiState(StickerProgress.UNAVAILABLE), StickerActions()) }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun emptyBook() {
        compose.setContent { PhotosTheme { StickerBookScreen(emptyList(), {}, {}, {}, {}) } }
        compose.onRoot().captureRoboImage()
    }
}
