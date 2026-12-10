/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import kotlin.math.abs

/** The Erase tool's fill (iOS `InpaintingTests`, "Filling"). */
class InpaintingTest {
    private val brush = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.4, 0.5), RetouchPoint(0.6, 0.5)))

    /** Fills every hole with pure red and counts its calls. */
    private class RedFill : InpaintingEngine {
        override val identifier = "red-${UUID.randomUUID()}"
        override val side = 256
        var calls = 0

        override fun fill(pixels: IntArray, holes: ByteArray): IntArray {
            calls++
            return IntArray(pixels.size) { if (holes[it] != 0.toByte()) RED else pixels[it] }
        }
    }

    private fun grey(value: Int, width: Int = 1000, height: Int = 600) =
        IntArray(width * height) { Pixels.argb(value, value, value) }

    private fun red(pixel: Int) = pixel shr 16 and 0xFF
    private fun green(pixel: Int) = pixel shr 8 and 0xFF

    @Before
    fun forget() = Inpainting.clearCache()

    @Test
    fun onlyTheStrokeIsFilled() {
        val engine = RedFill()
        val input = grey(128)
        val output = Inpainting.apply(input, 1000, 600, listOf(brush), engine)
        // The stroke runs from 40 % to 60 % across, in the middle.
        val inside = output[300 * 1000 + 500]
        assertTrue(red(inside) > 240 && green(inside) < 15)
        assertEquals(input[300 * 1000 + 100], output[300 * 1000 + 100])
        assertEquals(input[200 * 1000 + 500], output[200 * 1000 + 500])
        assertEquals(input[0], output[0])
    }

    @Test
    fun nothingToFillIsThePictureItself() {
        val input = grey(10, 10, 10)
        assertSame(input, Inpainting.apply(input, 10, 10, emptyList()))
    }

    /** Adjusting colours, undo and the next rendition reuse the filled areas; another picture fills again. */
    @Test
    fun filledAreasAreReused() {
        val engine = RedFill()
        val input = grey(128)
        val area = RetouchStroke.areaOf(
            ByteArray(40 * 30) {
                if (it % 40 in 5 until 15 &&
                    it / 40 in 10 until 20
                ) {
                    -1
                } else {
                    0
                }
            },
            40,
            30,
        )!!
        val one = listOf(brush)
        val two = one + area
        Inpainting.apply(input, 1000, 600, two, engine)
        assertEquals(2, engine.calls)
        Inpainting.apply(input, 1000, 600, two, engine)
        Inpainting.apply(input, 1000, 600, one, engine)
        assertEquals(2, engine.calls)
        Inpainting.apply(grey(77), 1000, 600, one, engine)
        assertEquals(3, engine.calls)
    }

    @Test
    fun windowsGiveContextAndStayOnThePicture() {
        // A small object: a window of the engine's side at full resolution.
        assertEquals(
            PixelWindow(0, 0, 800, 800),
            Inpainting.window(FractionRect(10.0, 10.0, 60.0, 50.0), 4000, 3000, 800),
        )
        // A large one: 2.2 times its size, scaled down for the engine.
        assertEquals(
            PixelWindow(400, 150, 2200, 2200),
            Inpainting.window(FractionRect(1000.0, 1000.0, 2000.0, 1500.0), 4000, 3000, 800),
        )
        // Larger than the picture: the whole picture.
        assertEquals(
            PixelWindow(0, 0, 4000, 3000),
            Inpainting.window(FractionRect(0.0, 0.0, 3900.0, 2900.0), 4000, 3000, 800),
        )
    }

    @Test
    fun theBasicFillContinuesTheSurroundings() {
        // A black square on white: filled, it is white again.
        val width = 600
        val height = 400
        val square = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x in 280 until 320 && y in 180 until 220) Pixels.argb(0, 0, 0) else Pixels.argb(255, 255, 255)
        }
        val stroke = RetouchStroke.brush(0.08, listOf(RetouchPoint(0.5, 0.5)))
        val filled = Inpainting.apply(square, width, height, listOf(stroke), DiffusionFill())
        assertTrue(red(filled[200 * width + 300]) > 245)
        // A gradient stays a gradient: the fill lies between its sides.
        val split = IntArray(width * height) {
            if (it % width <
                300
            ) {
                Pixels.argb(51, 51, 51)
            } else {
                Pixels.argb(204, 204, 204)
            }
        }
        val middle = red(Inpainting.apply(split, width, height, listOf(stroke), DiffusionFill())[200 * width + 300])
        assertTrue("$middle", middle in 111 until 220)
    }

    /** Strokes that touch are filled as one hole: no seam of the first fill remains around the second. */
    @Test
    fun touchingStrokesAreFilledTogether() {
        val width = 600
        val height = 400
        val input = IntArray(width * height) { index ->
            if (index % width in 250 until 350 && index / width in 190 until 210) {
                Pixels.argb(0, 0, 0)
            } else {
                Pixels.argb(200, 100, 50)
            }
        }
        val left = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.42, 0.5), RetouchPoint(0.5, 0.5)))
        val right = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.5, 0.5), RetouchPoint(0.58, 0.5)))
        val output = Inpainting.apply(input, width, height, listOf(left, right), DiffusionFill())
        for (x in 250 until 350 step 10) {
            val pixel = output[200 * width + x]
            assertTrue("$x: ${Integer.toHexString(pixel)}", abs(red(pixel) - 200) < 8 && abs(green(pixel) - 100) < 8)
        }
    }

    @Test
    fun distancesAreEuclidean() {
        val set = BooleanArray(9 * 9).also { it[4 * 9 + 4] = true }
        val distances = Distance.squared(set, 9)
        assertEquals(0f, distances[4 * 9 + 4])
        assertEquals(1f, distances[4 * 9 + 5])
        assertEquals(2f, distances[5 * 9 + 5])
        assertEquals(32f, distances[0])
    }

    private companion object {
        val RED = Pixels.argb(255, 0, 0)
    }
}
