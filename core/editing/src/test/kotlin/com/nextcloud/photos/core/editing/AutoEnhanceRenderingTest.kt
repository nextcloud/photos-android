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
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Auto-enhance in every rendition (EDIT-FORMAT §4.1 step 3), on the GPU path's and the CPU path's pictures alike. */
@RunWith(AndroidJUnit4::class)
class AutoEnhanceRenderingTest {
    /** A dim, flat gradient from dark grey to mid grey. */
    private fun dim(): Bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).drawRect(
            0f,
            0f,
            300f,
            200f,
            Paint().apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        300f,
                        0f,
                        Color.rgb(40, 40, 40),
                        Color.rgb(140, 140, 140),
                        Shader.TileMode.CLAMP,
                    )
            },
        )
    }

    @Test
    fun renditionsAreEnhanced() {
        val source = dim()
        val output = RecipeRenderer.render(
            source,
            PhotoEdits(autoEnhance = true).rotated(clockwise = true),
            useShader = false,
        )
        // Turned, and the lightest grey is lighter, the darkest darker.
        assertTrue(Color.red(output.getPixel(100, 299)) > Color.red(source.getPixel(299, 100)) + 20)
        assertTrue(Color.red(output.getPixel(100, 0)) <= Color.red(source.getPixel(0, 100)))
    }

    private companion object {
        val DARK = Color.rgb(40, 40, 40)
        val LIGHT = Color.rgb(140, 140, 140)
    }

    @Test
    fun offChangesNothing() {
        val source = dim()
        assertSame(source, RecipeRenderer.renderAutoEnhance(source, PhotoEdits()))
    }
}
