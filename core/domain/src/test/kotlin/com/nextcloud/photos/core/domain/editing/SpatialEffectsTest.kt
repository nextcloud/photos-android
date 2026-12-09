/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.random.Random

/** Noise reduction, sharpness and vignette (docs/EDIT-FORMAT.md §4.2, §4.3) on small pictures. */
class SpatialEffectsTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun red(pixel: Int) = pixel shr 16 and 0xFF
    private fun green(pixel: Int) = pixel shr 8 and 0xFF
    private fun blue(pixel: Int) = pixel and 0xFF

    @Test
    fun theColourRadiusFollowsThePicturesSize() {
        assertEquals(10.0, SpatialEffects.colorRadius(1.0, 4000, 3000), 1e-9)
        assertEquals(1.0, SpatialEffects.colorRadius(0.5, 800, 600), 1e-9)
        // Too small to matter on a grid tile.
        assertNull(SpatialEffects.blurField(IntArray(64 * 64), 64, 64, SpatialEffects.colorRadius(1.0, 64, 64)))
    }

    @Test
    fun aBlurredFieldOfOneColourIsThatColour() {
        val pixels = IntArray(40 * 30) { rgb(200, 100, 50) }
        val field = SpatialEffects.blurField(pixels, 40, 30, 6.0)!!
        assertEquals(3, field.scale)
        val (r, g, b) = field.sample(17, 11)
        assertEquals(200 / 255.0, r, 1e-9)
        assertEquals(100 / 255.0, g, 1e-9)
        assertEquals(50 / 255.0, b, 1e-9)
    }

    @Test
    fun theColourBlendKeepsTheLuminosity() {
        val backdrop = Triple(0.2, 0.6, 0.3)
        val (r, g, b) = SpatialEffects.colorBlend(Triple(0.9, 0.1, 0.1), backdrop)
        val luminosity = { c: Triple<Double, Double, Double> -> 0.3 * c.first + 0.59 * c.second + 0.11 * c.third }
        assertEquals(luminosity(backdrop), luminosity(Triple(r, g, b)), 1e-9)
        // The hue is the source's: red is the strongest channel.
        assertTrue(r > g && r > b)
    }

    @Test
    fun colourNoiseIsSmoothedAndTheBrightnessStays() {
        val random = Random(7)
        val width = 48
        val height = 48
        // Grey with blotches of colour that keep the same brightness.
        val pixels = IntArray(width * height) {
            val shift = random.nextInt(-30, 31)
            rgb(128 + shift, 128 - shift / 2, 128)
        }
        val field = SpatialEffects.blurField(pixels, width, height, 4.0)
        val out = SpatialEffects.denoise(pixels, width, height, 0.0, field)
        fun spread(values: IntArray) = values.map { red(it) - green(it) }.let { list ->
            val mean = list.average()
            list.sumOf { (it - mean).pow(2) } / list.size
        }
        assertTrue(spread(out) < spread(pixels) / 4)
    }

    @Test
    fun luminanceNoiseIsSmoothedButEdgesStay() {
        val random = Random(3)
        val width = 32
        val height = 16
        // Dark left half, bright right half, with grain.
        val pixels = IntArray(width * height) { index ->
            val base = if (index % width < width / 2) 40 else 210
            val value = (base + random.nextInt(-8, 9)).coerceIn(0, 255)
            rgb(value, value, value)
        }
        val out = SpatialEffects.denoise(pixels, width, height, 1.0, null)
        fun grain(values: IntArray) =
            (0 until height).flatMap { y -> (2 until 12).map { x -> red(values[y * width + x]) } }
                .let { list -> list.map { (it - list.average()).pow(2) }.average() }
        assertTrue(grain(out) < grain(pixels) / 2)
        // The edge between the halves stays sharp.
        assertTrue(red(out[5 * width + width / 2 - 1]) < 70)
        assertTrue(red(out[5 * width + width / 2]) > 180)
    }

    @Test
    fun sharpnessLeavesFlatAreasAndStrengthensEdges() {
        val width = 12
        val height = 4
        val pixels = IntArray(width * height) { index ->
            if (index % width <
                width / 2
            ) {
                rgb(80, 80, 80)
            } else {
                rgb(160, 160, 160)
            }
        }
        val out = SpatialEffects.detail(pixels, width, height, sharpness = 1.0, vignette = 0.0)
        assertEquals(80, red(out[1 * width + 1]))
        assertEquals(160, red(out[1 * width + width - 2]))
        assertTrue(red(out[1 * width + width / 2 - 1]) < 80)
        assertTrue(red(out[1 * width + width / 2]) > 160)
    }

    @Test
    fun theVignetteDarkensTheCornersInLinearLight() {
        val width = 21
        val height = 21
        val pixels = IntArray(width * height) { rgb(200, 200, 200) }
        val out = SpatialEffects.detail(pixels, width, height, sharpness = 0.0, vignette = 2.0)
        assertEquals(200, red(out[10 * width + 10]))
        val corner = red(out[0])
        assertTrue(corner < 120)
        // By hand: the corner pixel's middle is 14.14 of 14.85 from the middle.
        val distance = kotlin.math.hypot(10.0, 10.0) / (kotlin.math.hypot(21.0, 21.0) / 2)
        val k = cos(distance * PI / 4)
        val factor = 1 - 2.0 * SpatialEffects.VIGNETTE_STRENGTH * (1 - k.pow(4))
        val expected = ColorAdjust.linearToSrgb(ColorAdjust.srgbToLinear(200 / 255.0) * factor) * 255
        assertEquals(expected, corner.toDouble(), 0.6)
        assertEquals(blue(out[0]), corner)
        assertNotNull(out)
    }
}
