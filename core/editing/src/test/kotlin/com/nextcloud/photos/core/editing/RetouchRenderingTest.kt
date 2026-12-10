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
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Removed objects in every rendition (SPEC §7.16, EDIT-FORMAT §4.9; iOS `renditionsRemoveTheStrokes`). */
@RunWith(AndroidJUnit4::class)
class RetouchRenderingTest {
    private fun dotOnWhite(): Bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawRect(290f, 190f, 310f, 210f, Paint().apply { color = Color.BLACK })
        }
    }

    private val stroke = RetouchStroke.brush(0.06, listOf(RetouchPoint(0.5, 0.5)))

    @Test
    fun renditionsRemoveTheStrokes() {
        val edits = PhotoEdits(retouch = listOf(stroke)).rotated(clockwise = true)
        val output = RecipeRenderer.render(dotOnWhite(), edits, useShader = false)
        assertEquals(400, output.width)
        assertEquals(600, output.height)
        assertTrue(Color.red(output.getPixel(200, 300)) > 230)
    }

    /** Removal comes before the colours: the filled area is adjusted like the rest of the photo. */
    @Test
    fun removalComesBeforeTheColours() {
        val edits = PhotoEdits(retouch = listOf(stroke)).with(Adjustment.EXPOSURE, -1.0)
        val output = RecipeRenderer.render(dotOnWhite(), edits, useShader = false)
        assertEquals(output.getPixel(10, 10), output.getPixel(300, 200))
    }

    @Test
    fun withoutStrokesNothingIsFilled() {
        val source = dotOnWhite()
        assertSame(source, RecipeRenderer.renderRetouch(source, PhotoEdits()))
    }
}
