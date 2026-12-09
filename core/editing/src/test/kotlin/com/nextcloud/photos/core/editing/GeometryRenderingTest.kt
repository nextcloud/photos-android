/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The geometry drawn on a picture (EDIT-FORMAT.md §4.8): a 40 × 30 card with red, green, blue and white quarters
 * (top left, top right, bottom left, bottom right); where each quarter ends up after the edit.
 */
@RunWith(AndroidJUnit4::class)
class GeometryRenderingTest {
    private fun card(): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        fun fill(color: Int, left: Int, top: Int) {
            paint.color = color
            canvas.drawRect(left.toFloat(), top.toFloat(), left + WIDTH / 2f, top + HEIGHT / 2f, paint)
        }
        fill(Color.RED, 0, 0)
        fill(Color.GREEN, WIDTH / 2, 0)
        fill(Color.BLUE, 0, HEIGHT / 2)
        fill(Color.WHITE, WIDTH / 2, HEIGHT / 2)
        return bitmap
    }

    /** The colours at the four corners ([inset] px in): top left, top right, bottom left, bottom right. */
    private fun Bitmap.corners(inset: Int = 2) = listOf(
        getPixel(inset, inset),
        getPixel(width - 1 - inset, inset),
        getPixel(inset, height - 1 - inset),
        getPixel(width - 1 - inset, height - 1 - inset),
    )

    @Test
    fun quarterTurnRight() {
        val turned = RecipeRenderer.render(card(), PhotoEdits(rotation = 1))
        assertEquals(HEIGHT, turned.width)
        assertEquals(WIDTH, turned.height)
        assertEquals(listOf(Color.BLUE, Color.RED, Color.WHITE, Color.GREEN), turned.corners())
    }

    @Test
    fun flipMirrorsLeftAndRight() {
        val flipped = RecipeRenderer.render(card(), PhotoEdits(flipped = true))
        assertEquals(listOf(Color.GREEN, Color.RED, Color.WHITE, Color.BLUE), flipped.corners())
    }

    /** As the user taps "Rotate left" then "Flip": the mirror applies to the turned picture. */
    @Test
    fun turnThenMirror() {
        val edits = PhotoEdits().rotated(clockwise = false).flipped()
        val result = RecipeRenderer.render(card(), edits)
        // Turned left: green, white over red, blue; mirrored: white, green over blue, red.
        assertEquals(listOf(Color.WHITE, Color.GREEN, Color.BLUE, Color.RED), result.corners())
    }

    @Test
    fun cropKeepsTheChosenArea() {
        val cropped = RecipeRenderer.render(card(), PhotoEdits(crop = CropRect(0.5, 0.5, 0.5, 0.5)))
        assertEquals(WIDTH / 2, cropped.width)
        assertEquals(HEIGHT / 2, cropped.height)
        assertTrue(cropped.corners().all { it == Color.WHITE })
        val square = RecipeRenderer.render(card(), PhotoEdits(aspect = CropAspect.SQUARE))
        assertEquals(HEIGHT, square.width)
        assertEquals(HEIGHT, square.height)
    }

    /** Straightened pictures are filled to the edges: no black or transparent corners. */
    @Test
    fun straightenFillsTheFrame() {
        val straightened = RecipeRenderer.render(card(), PhotoEdits(straighten = 12.0))
        assertTrue(straightened.width < WIDTH)
        assertEquals(listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE), straightened.corners(inset = 4))
    }

    /** Colours first, then the geometry: the same as each on its own. */
    @Test
    fun colourAndGeometryTogether() {
        val edits = PhotoEdits(rotation = 2).with(Adjustment.SATURATION, 0.0)
        val result = RecipeRenderer.render(card(), edits, useShader = false)
        val topLeft = result.getPixel(2, 2)
        // The white quarter (now top left) stays white; the others turned grey.
        assertEquals(Color.WHITE, topLeft)
        val grey = result.getPixel(result.width - 3, result.height - 3)
        assertEquals(Color.red(grey), Color.green(grey))
        assertEquals(Color.green(grey), Color.blue(grey))
    }

    private companion object {
        const val WIDTH = 40
        const val HEIGHT = 30
    }
}
