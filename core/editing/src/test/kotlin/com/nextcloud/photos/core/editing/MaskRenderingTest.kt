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
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskBlend
import com.nextcloud.photos.core.domain.editing.MaskField
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Golden tests of masks (SPEC §7.16, docs/EDIT-FORMAT.md §4.6): the AGSL mask shader (Robolectric's native Skia) and
 * the CPU against the reference [MaskBlend] (ΔE < 2), the whole look with masks on the GPU and the CPU (ΔE < 3, as the
 * other whole-look test), the built-in mask presets, and masks that find nothing.
 */
@RunWith(AndroidJUnit4::class)
class MaskRenderingTest {
    @After
    fun resetSegmenter() {
        EditMasks.segmenter = MaskSegmenter.None
    }

    /** The adjustments a mask has, each at an end of its range, and a combination with sharpness. */
    private val masks: List<MaskAdjustment> = MaskAdjustment.ADJUSTMENTS.map { adjustment ->
        val end = if (adjustment.neutral == adjustment.min) adjustment.max else adjustment.min
        MaskAdjustment(MaskTarget.SKY).with(adjustment, end)
    } + BuiltInPreset.DRAMATIC_SKY.recipe.edits.masks + BuiltInPreset.PORTRAIT.recipe.edits.masks +
        MaskAdjustment(MaskTarget.PEOPLE)
            .with(Adjustment.EXPOSURE, 0.6)
            .with(Adjustment.SHARPNESS, 1.2)
            .with(Adjustment.WARMTH, -0.4)

    /** A soft round mask, smaller than the card: the shader and the CPU scale it up alike. */
    private val field: MaskField = run {
        val size = 34
        MaskField(
            ByteArray(size * size) { index ->
                val distance = hypot(index % size - size / 2.0, index / size - size / 2.0) / (size / 2.0)
                ((1 - distance).coerceIn(0.0, 1.0) * 255 * 1.5).coerceAtMost(255.0).toInt().toByte()
            },
            size,
            size,
        )
    }

    @Test
    fun shaderMatchesTheReference() {
        val card = noisyCard()
        val pixels = pixels(card)
        for (mask in masks) {
            for (coverage in listOf(field, field.inverted())) {
                val expected = MaskBlend.apply(pixels, card.width, card.height, mask, coverage)
                assertSame("$mask", expected, RecipeRenderer.shaderMask(card, mask, coverage), MAX_DELTA_E)
            }
        }
    }

    @Test
    fun cpuMatchesTheReference() {
        val card = noisyCard()
        val pixels = pixels(card)
        for (mask in masks) {
            val expected = MaskBlend.apply(pixels, card.width, card.height, mask, field)
            assertSame("$mask", expected, RecipeRenderer.renderMask(card, mask, field, useShader = false), 0.01)
        }
    }

    /** Dramatic Sky on a picture with a sky: the sky changes, the ground does not; the GPU and the CPU agree. */
    @Test
    fun dramaticSkyDarkensTheSkyOnly() {
        val card = landscape()
        val edits = BuiltInPreset.DRAMATIC_SKY.recipe.edits
        val gpu = RecipeRenderer.renderLook(card, edits, useShader = true)
        val cpu = RecipeRenderer.renderLook(card, edits, useShader = false)
        assertSame("dramatic sky", pixels(cpu), gpu, WHOLE_LOOK_DELTA_E)
        val skyBefore = luma(card.getPixel(SIZE / 2, SIZE / 8))
        val skyAfter = luma(cpu.getPixel(SIZE / 2, SIZE / 8))
        assertTrue("sky $skyBefore → $skyAfter", skyAfter < skyBefore - 0.05)
        assertEquals(card.getPixel(SIZE / 2, SIZE - 4), cpu.getPixel(SIZE / 2, SIZE - 4))
    }

    /** Portrait Pop with a subject: brighter subject, darker background; everything with a filter and sharpness. */
    @Test
    fun portraitWithASubject() {
        EditMasks.segmenter = RoundSubject
        val card = noisyCard()
        val edits = BuiltInPreset.PORTRAIT.recipe.edits.copy(filter = PhotoFilter.VIVID)
            .with(Adjustment.SHARPNESS, 0.4)
            .with(Adjustment.VIGNETTE, 0.8)
        val gpu = RecipeRenderer.renderLook(card, edits, useShader = true)
        val cpu = RecipeRenderer.renderLook(card, edits, useShader = false)
        assertSame("portrait", pixels(cpu), gpu, WHOLE_LOOK_DELTA_E)
        val plain = RecipeRenderer.renderLook(card, edits.copy(masks = emptyList()), useShader = false)
        assertTrue(luma(cpu.getPixel(SIZE / 2, SIZE / 2)) > luma(plain.getPixel(SIZE / 2, SIZE / 2)))
        assertTrue(luma(cpu.getPixel(SIZE / 2, 2)) < luma(plain.getPixel(SIZE / 2, 2)))
    }

    /** A mask this device cannot find changes nothing (EDIT-FORMAT §4.6): Portrait Pop on F-Droid. */
    @Test
    fun aMaskThatCannotBeFoundChangesNothing() {
        val card = noisyCard()
        assertTrue(RecipeRenderer.render(card, BuiltInPreset.PORTRAIT.recipe.edits) === card)
        assertEquals(setOf(MaskTarget.SKY), EditMasks.targets)
    }

    /** Without a subject, the subject's mask changes nothing and the background is the whole picture (as iOS). */
    @Test
    fun theBackgroundOfAPictureWithoutSubjectIsEverything() {
        EditMasks.segmenter = NoSubject
        val card = noisyCard()
        val background = MaskAdjustment(MaskTarget.BACKGROUND).with(Adjustment.EXPOSURE, -0.5)
        val subject = MaskAdjustment(MaskTarget.SUBJECT).with(Adjustment.EXPOSURE, 0.5)
        assertEquals(EditMasks.Lookup.NotFound, EditMasks.find(subject, card))
        val masked = RecipeRenderer.renderLook(card, PhotoEdits(masks = listOf(background, subject)), false)
        val everywhere = RecipeRenderer.renderLook(card, PhotoEdits().with(Adjustment.EXPOSURE, -0.5), false)
        assertSame("background", pixels(everywhere), masked, ROUNDING)
        assertEquals(
            setOf(MaskTarget.SUBJECT, MaskTarget.BACKGROUND, MaskTarget.SKY),
            EditMasks.targets,
        )
    }

    /** A subject in the middle of the picture: a disc. */
    private object RoundSubject : MaskSegmenter {
        override val targets = setOf(MaskTarget.SUBJECT)

        override fun segment(target: MaskTarget, picture: Bitmap): Segmentation {
            val width = picture.width
            val height = picture.height
            return Segmentation.Found(
                MaskField(
                    ByteArray(width * height) { index ->
                        val distance = hypot(index % width - width / 2.0, index / width - height / 2.0)
                        if (distance < width / 4.0) -1 else 0
                    },
                    width,
                    height,
                ),
            )
        }
    }

    private object NoSubject : MaskSegmenter {
        override val targets = setOf(MaskTarget.SUBJECT)

        override fun segment(target: MaskTarget, picture: Bitmap): Segmentation = Segmentation.NotFound
    }

    /** [rendered] has the pixels [expected] within [tolerance] (CIE 1976 ΔE). */
    private fun assertSame(name: String, expected: IntArray, rendered: Bitmap, tolerance: Double) {
        var worst = 0.0
        var where = ""
        for (y in 0 until rendered.height) {
            for (x in 0 until rendered.width) {
                val a = triple(expected[y * rendered.width + x])
                val b = triple(rendered.getPixel(x, y))
                val difference = deltaE(a, b)
                if (difference > worst) {
                    worst = difference
                    where = "($x, $y) expected $a, rendered $b"
                }
            }
        }
        assertTrue("$name: ΔE $worst at $where", worst <= tolerance)
    }

    private fun luma(pixel: Int) = ColorAdjust.LUMA_R * Color.red(pixel) / CHANNEL +
        ColorAdjust.LUMA_G * Color.green(pixel) / CHANNEL + ColorAdjust.LUMA_B * Color.blue(pixel) / CHANNEL

    private fun triple(pixel: Int) =
        Triple(Color.red(pixel) / CHANNEL, Color.green(pixel) / CHANNEL, Color.blue(pixel) / CHANNEL)

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    /** Larger than the GPU threshold of [RecipeRenderer]: hues across, dark and bright halves, grain. */
    private fun noisyCard(): Bitmap = card { x, y, grain ->
        val base = Color.HSVToColor(floatArrayOf(x * 360f / SIZE, 0.6f, if (y < SIZE / 2) 0.35f else 0.85f))
        Color.rgb(
            (Color.red(base) + grain).coerceIn(0, 255),
            (Color.green(base) + grain).coerceIn(0, 255),
            (Color.blue(base) + grain).coerceIn(0, 255),
        )
    }

    /** A smooth blue sky over textured green land. */
    private fun landscape(): Bitmap = card { x, y, grain ->
        if (y < SIZE * 2 / 3) {
            Color.rgb(60 + y / 8, 130 + y / 8, 225)
        } else {
            val bright = (x + y) % 2 == 0
            Color.rgb(40 + grain.coerceAtLeast(0), if (bright) 160 else 100, 40)
        }
    }

    private fun card(color: (Int, Int, Int) -> Int): Bitmap {
        val random = Random(SEED)
        val pixels = IntArray(SIZE * SIZE) { index ->
            color(index % SIZE, index / SIZE, random.nextInt(-GRAIN, GRAIN + 1))
        }
        return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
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
        const val SIZE = 272
        const val CHANNEL = 255.0
        const val MAX_DELTA_E = 2.0
        const val WHOLE_LOOK_DELTA_E = 3.0

        /** One level of 255 apart at most. */
        const val ROUNDING = 0.5
        const val GRAIN = 12
        const val SEED = 7
    }
}
