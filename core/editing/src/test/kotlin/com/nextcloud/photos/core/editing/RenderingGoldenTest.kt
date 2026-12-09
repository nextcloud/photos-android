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
import com.nextcloud.photos.core.domain.editing.BandAdjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.ColorLook
import com.nextcloud.photos.core.domain.editing.ColorMixer
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import com.nextcloud.photos.core.domain.editing.SpatialEffects
import com.nextcloud.photos.core.domain.editing.ToneCurve
import com.nextcloud.photos.core.domain.editing.ToneCurves
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cbrt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Golden tests of the rendering (SPEC §7.16: "rendering must match … within a tolerance, ΔE < 2"): the AGSL shaders
 * (run by Robolectric's native Skia, as on a device) and the CPU renderer against the reference arithmetic of
 * [ColorLook.apply] and [SpatialEffects], pixel by pixel on a small test card of hues, saturations and greys.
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
    ) + lookCases

    /** Curves, each colour range, each filter and the built-in presets. */
    private val lookCases: List<PhotoEdits>
        get() = listOf(
            PhotoEdits(curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.0, 0.25 to 0.15, 0.75 to 0.85, 1.0 to 1.0))),
            PhotoEdits(
                curves = ToneCurves(
                    rgb = ToneCurve.of(0.0 to 0.1, 0.5 to 0.6, 1.0 to 0.9),
                    red = ToneCurve.of(0.0 to 0.0, 1.0 to 0.7),
                    blue = ToneCurve.of(0.0 to 0.2, 0.5 to 0.4, 1.0 to 1.0),
                ),
            ),
        ) + ColorBand.entries.map { band ->
            PhotoEdits(
                colorMixer = ColorMixer().with(band, BandAdjustment(hue = 0.8, saturation = -0.6, luminance = 0.7)),
            )
        } + PhotoEdits(
            colorMixer = ColorMixer()
                .with(ColorBand.BLUE, BandAdjustment(saturation = 1.0, luminance = -1.0))
                .with(ColorBand.ORANGE, BandAdjustment(hue = -1.0, saturation = 0.5)),
        ) + PhotoFilter.entries.map { PhotoEdits(filter = it) } +
            BuiltInPreset.entries.filter { it.segmentations.isEmpty() }.map { preset ->
                val edits = preset.recipe.edits
                edits.copy(adjustments = edits.adjustments.filterKeys { key -> key !in SPATIAL })
            } +
            PhotoEdits(
                filter = PhotoFilter.VIVID_WARM,
                curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.05, 1.0 to 1.0)),
            )
                .with(Adjustment.EXPOSURE, 0.4)

    @Test
    fun shaderMatchesTheReference() {
        for (edits in cases) {
            val look = ColorLook.of(edits)
            assertMatches(edits, look, RecipeRenderer.shaderColor(testCard(), look))
        }
    }

    @Test
    fun cpuMatchesTheReference() {
        for (edits in cases) {
            val look = ColorLook.of(edits)
            assertMatches(edits, look, RecipeRenderer.cpuColor(testCard(), look))
        }
    }

    @Test
    fun denoiseShaderMatchesTheReference() {
        val card = noisyCard()
        val pixels = pixels(card)
        for ((luminance, color) in listOf(1.0 to 0.0, 0.0 to 1.0, 0.45 to 0.7)) {
            val field = SpatialEffects.blurField(pixels, card.width, card.height, color * BLUR_PER_STRENGTH)
            val expected = SpatialEffects.denoise(pixels, card.width, card.height, luminance, field)
            assertSame("denoise $luminance/$color", expected, RecipeRenderer.shaderDenoise(card, luminance, field))
        }
    }

    @Test
    fun detailShaderMatchesTheReference() {
        val card = noisyCard()
        val pixels = pixels(card)
        for ((sharpness, vignette) in listOf(2.0 to 0.0, 0.0 to 2.0, 0.7 to 1.2)) {
            val expected = SpatialEffects.detail(pixels, card.width, card.height, sharpness, vignette)
            assertSame("detail $sharpness/$vignette", expected, RecipeRenderer.shaderDetail(card, sharpness, vignette))
        }
    }

    /**
     * Every step at once, on the GPU and on the CPU, give the same picture: within ΔE 3, as each of the three passes
     * rounds to 8 bits and sharpening amplifies a difference of one level (each step alone is within ΔE 2 above).
     */
    @Test
    fun theWholeLookIsTheSameOnTheGpuAndTheCpu() {
        val card = noisyCard()
        val edits = PhotoEdits(filter = PhotoFilter.VIVID, curves = BuiltInPreset.MATTE.recipe.edits.curves)
            .with(Adjustment.NOISE_REDUCTION, 0.5)
            .with(Adjustment.SHARPNESS, 0.5)
            .with(Adjustment.VIGNETTE, 1.0)
            .with(Adjustment.EXPOSURE, 0.3)
        val gpu = RecipeRenderer.renderLook(card, edits, useShader = true)
        val cpu = RecipeRenderer.renderLook(card, edits, useShader = false)
        assertSame("whole look", pixels(cpu), gpu, WHOLE_LOOK_DELTA_E)
    }

    @Test
    fun anEditThatChangesNothingKeepsThePicture() {
        val card = testCard()
        assertTrue(RecipeRenderer.render(card, PhotoEdits()) === card)
    }

    private fun assertMatches(edits: PhotoEdits, look: ColorLook, rendered: Bitmap) {
        val card = testCard()
        var worst = 0.0
        var where = ""
        for (y in 0 until SIZE) {
            for (x in 0 until SIZE) {
                val input = card.getPixel(x, y)
                val expected = look.apply(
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
        assertTrue("$edits: ΔE $worst at $where", worst < MAX_DELTA_E)
    }

    /** [rendered] has the pixels [expected] within ΔE 2. */
    private fun assertSame(name: String, expected: IntArray, rendered: Bitmap, tolerance: Double = MAX_DELTA_E) {
        var worst = 0.0
        var where = ""
        for (y in 0 until rendered.height) {
            for (x in 0 until rendered.width) {
                val a = expected[y * rendered.width + x]
                val b = rendered.getPixel(x, y)
                val difference = deltaE(triple(a), triple(b))
                if (difference > worst) {
                    worst = difference
                    where = "($x, $y) expected ${triple(a)}, rendered ${triple(b)}"
                }
            }
        }
        assertTrue("$name: ΔE $worst at $where", worst < tolerance)
    }

    private fun triple(pixel: Int) =
        Triple(Color.red(pixel) / CHANNEL, Color.green(pixel) / CHANNEL, Color.blue(pixel) / CHANNEL)

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    /**
     * A card larger than the GPU threshold of [RecipeRenderer] (so the whole look runs on the GPU): colours with grain
     * and blotches, a sharp edge and smooth gradients.
     */
    private fun noisyCard(): Bitmap {
        val random = Random(SEED)
        val bitmap = Bitmap.createBitmap(NOISY_SIZE, NOISY_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(NOISY_SIZE * NOISY_SIZE) { index ->
            val x = index % NOISY_SIZE
            val y = index / NOISY_SIZE
            val base = Color.HSVToColor(
                floatArrayOf(
                    x * 360f / NOISY_SIZE,
                    0.6f,
                    if (y <
                        NOISY_SIZE / 2
                    ) {
                        0.35f
                    } else {
                        0.85f
                    },
                ),
            )
            val grain = random.nextInt(-GRAIN, GRAIN + 1)
            Color.rgb(
                (Color.red(base) + grain).coerceIn(0, 255),
                (Color.green(base) + grain).coerceIn(0, 255),
                (Color.blue(base) + grain).coerceIn(0, 255),
            )
        }
        bitmap.setPixels(pixels, 0, NOISY_SIZE, 0, 0, NOISY_SIZE, NOISY_SIZE)
        return bitmap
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
        const val WHOLE_LOOK_DELTA_E = 3.0
        const val NOISY_SIZE = 272
        const val GRAIN = 12
        const val SEED = 11
        const val BLUR_PER_STRENGTH = 6.0
        val SPATIAL = setOf(
            Adjustment.NOISE_REDUCTION,
            Adjustment.COLOR_NOISE_REDUCTION,
            Adjustment.SHARPNESS,
            Adjustment.VIGNETTE,
        )
    }
}
