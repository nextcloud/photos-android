/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cbrt
import kotlin.math.sqrt

/**
 * Golden tests of the colour rendering (SPEC §7.16: "rendering must match … within a tolerance, ΔE < 2"): the AGSL
 * shader (run by Robolectric's native Skia, as on a device) and the CPU renderer against the reference arithmetic of
 * [ColorAdjust.apply], pixel by pixel on a small test card of hues, saturations and greys.
 */
@RunWith(AndroidJUnit4::class)
class RenderingGoldenTest {
    /** Each adjustment at both ends of its range, and the combinations the editor makes most. */
    private val cases: List<PhotoEdits> = Adjustment.entries.flatMap { adjustment ->
        listOf(adjustment.min, adjustment.max).map { PhotoEdits().with(adjustment, it) }
    } + listOf(
        PhotoEdits()
            .with(Adjustment.EXPOSURE, 0.6)
            .with(Adjustment.CONTRAST, 1.2)
            .with(Adjustment.SHADOWS, 0.4)
            .with(Adjustment.HIGHLIGHTS, 0.7)
            .with(Adjustment.WARMTH, 0.3),
        PhotoEdits()
            .with(Adjustment.EXPOSURE, -0.8)
            .with(Adjustment.BRIGHTNESS, 0.1)
            .with(Adjustment.SATURATION, 1.4)
            .with(Adjustment.VIBRANCE, -0.5)
            .with(Adjustment.TINT, -0.6),
    )

    @Test
    fun shaderMatchesTheReference() {
        for (edits in cases) {
            val adjust = ColorAdjust.of(edits)
            assertMatches(edits, adjust, RecipeRenderer.shaderColor(testCard(), adjust))
        }
    }

    @Test
    fun cpuMatchesTheReference() {
        for (edits in cases) {
            val adjust = ColorAdjust.of(edits)
            assertMatches(edits, adjust, RecipeRenderer.cpuColor(testCard(), adjust))
        }
    }

    @Test
    fun anEditThatChangesNothingKeepsThePicture() {
        val card = testCard()
        assertTrue(RecipeRenderer.render(card, PhotoEdits()) === card)
    }

    private fun assertMatches(edits: PhotoEdits, adjust: ColorAdjust, rendered: Bitmap) {
        val card = testCard()
        var worst = 0.0
        var where = ""
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                val input = card.getPixel(x, y)
                val expected = adjust.apply(
                    Color.red(input) / CHANNEL,
                    Color.green(input) / CHANNEL,
                    Color.blue(input) / CHANNEL,
                )
                val output = rendered.getPixel(x, y)
                val actual = Triple(
                    Color.red(output) / CHANNEL,
                    Color.green(output) / CHANNEL,
                    Color.blue(output) / CHANNEL,
                )
                val difference = deltaE(expected, actual)
                if (difference > worst) {
                    worst = difference
                    where = "($x, $y) expected $expected, rendered $actual"
                }
            }
        }
        assertTrue("${edits.adjustments}: ΔE $worst at $where", worst < MAX_DELTA_E)
    }

    /** Hues across, from saturated (top) to grey (bottom), and a row of greys from black to white. */
    private fun testCard(): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                val color = if (y == SIZE - 1) {
                    val grey = (x * 255.0 / (SIZE - 1)).toInt()
                    Color.rgb(grey, grey, grey)
                } else {
                    val hue = x * 360f / SIZE
                    val saturation = 1f - y.toFloat() / (SIZE - 1)
                    val value = 0.25f + 0.75f * ((x + y) % 4) / 3f
                    Color.HSVToColor(floatArrayOf(hue, saturation, value))
                }
                bitmap.setPixel(x, y, color)
            }
        }
        return bitmap
    }

    /** CIE 1976 ΔE between two sRGB colours (D65). */
    private fun deltaE(a: Triple<Double, Double, Double>, b: Triple<Double, Double, Double>): Double {
        val (l1, a1, b1) = lab(a)
        val (l2, a2, b2) = lab(b)
        return sqrt((l1 - l2) * (l1 - l2) + (a1 - a2) * (a1 - a2) + (b1 - b2) * (b1 - b2))
    }

    private fun lab(rgb: Triple<Double, Double, Double>): Triple<Double, Double, Double> {
        val r = ColorAdjust.srgbToLinear(rgb.first)
        val g = ColorAdjust.srgbToLinear(rgb.second)
        val b = ColorAdjust.srgbToLinear(rgb.third)
        val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
        fun f(t: Double) = if (t > 216.0 / 24389) cbrt(t) else (24389.0 / 27 * t + 16) / 116
        return Triple(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }

    private companion object {
        const val SIZE = 16
        const val CHANNEL = 255.0
        const val MAX_DELTA_E = 2.0
    }
}
