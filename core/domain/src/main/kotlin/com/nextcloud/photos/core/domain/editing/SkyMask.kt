/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The sky of a small picture (docs/EDIT-FORMAT.md §4.6, exactly iOS `EditMasks.skyMask`): no platform segments the
 * sky, so pixels that look like sky — blue, or bright and nearly colourless (overcast), or bright and warm in the upper
 * half (a sunset) — and are smooth (no texture of leaves or walls) are candidates; the sky is every candidate connected
 * to the top edge through candidates whose brightness changes slowly. What is not sky and does not reach the bottom
 * edge lies inside the sky (a cloud, a bird) and is sky too. Softened by a 3 × 3 average.
 */
object SkyMask {
    /** Long edge of the picture the heuristic reads (EDIT-FORMAT §4.6). */
    const val WORK_PIXELS = 192

    private const val SMOOTH = 0.07
    private const val LUMA_STEP = 0.05
    private const val MIN_SHARE = 0.02
    private const val BLUE_FROM = 185.0
    private const val BLUE_TO = 255.0
    private const val BLUE_MIN = 0.3
    private const val OVERCAST_SATURATION = 0.16
    private const val OVERCAST_MIN = 0.62
    private const val WARM_TO = 50.0
    private const val WARM_FROM = 330.0
    private const val WARM_MIN = 0.55
    private const val LUMA_R = 0.299
    private const val LUMA_G = 0.587
    private const val LUMA_B = 0.114
    private const val CHANNEL = 255.0
    private const val FULL = 255
    private const val BYTE = 0xFF
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8

    /**
     * The sky of packed ARGB [pixels] ([width] × [height], rows from the top): 255 for sky, 0 elsewhere, softened;
     * null when less than 2 % of the picture is sky.
     */
    // The iOS heuristic step by step.
    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount", "NestedBlockDepth")
    fun find(pixels: IntArray, width: Int, height: Int): MaskField? {
        if (width <= 2 || height <= 2 || pixels.size < width * height) return null
        val count = width * height
        val red = DoubleArray(count) { (pixels[it] shr RED_SHIFT and BYTE) / CHANNEL }
        val green = DoubleArray(count) { (pixels[it] shr GREEN_SHIFT and BYTE) / CHANNEL }
        val blue = DoubleArray(count) { (pixels[it] and BYTE) / CHANNEL }
        val luma = DoubleArray(count) { LUMA_R * red[it] + LUMA_G * green[it] + LUMA_B * blue[it] }
        val candidate = BooleanArray(count)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val r = red[index]
                val g = green[index]
                val b = blue[index]
                val maximum = max(r, max(g, b))
                val minimum = min(r, min(g, b))
                val saturation = if (maximum > 0) (maximum - minimum) / maximum else 0.0
                val hue = ColorMixer.hsl(r, g, b).first
                val isBlue = hue in BLUE_FROM..BLUE_TO && b >= r && maximum > BLUE_MIN
                val overcast = saturation < OVERCAST_SATURATION && maximum > OVERCAST_MIN
                val warm = (hue <= WARM_TO || hue >= WARM_FROM) && maximum > WARM_MIN && y < height / 2
                val left = luma[y * width + max(0, x - 1)]
                val right = luma[y * width + min(width - 1, x + 1)]
                val up = luma[max(0, y - 1) * width + x]
                val down = luma[min(height - 1, y + 1) * width + x]
                val gradient = abs(right - left) + abs(down - up)
                candidate[index] = (isBlue || overcast || warm) && gradient < SMOOTH
            }
        }
        // Grown from the top edge through candidates whose brightness changes slowly.
        val sky = BooleanArray(count)
        val queue = IntArray(count)
        var tail = 0
        for (index in 0 until width) {
            if (candidate[index]) {
                sky[index] = true
                queue[tail++] = index
            }
        }
        var head = 0
        while (head < tail) {
            val index = queue[head++]
            forNeighbours(index, width, height) { next ->
                if (!sky[next] && candidate[next] && abs(luma[next] - luma[index]) < LUMA_STEP) {
                    sky[next] = true
                    queue[tail++] = next
                }
            }
        }
        if (sky.count { it } < count * MIN_SHARE) return null
        // Holes: what is not sky and does not reach the bottom edge through other such pixels lies inside the sky.
        val ground = BooleanArray(count)
        val stack = IntArray(count)
        var size = 0
        for (index in (height - 1) * width until count) {
            if (!sky[index]) {
                ground[index] = true
                stack[size++] = index
            }
        }
        while (size > 0) {
            val index = stack[--size]
            forNeighbours(index, width, height) { next ->
                if (!sky[next] && !ground[next]) {
                    ground[next] = true
                    stack[size++] = next
                }
            }
        }
        for (index in 0 until count) if (!ground[index]) sky[index] = true
        // Softened by a 3 × 3 average: the edge-preserving upsampling then follows the picture's own edges.
        val mask = ByteArray(count)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                var samples = 0
                for (ny in max(0, y - 1)..min(height - 1, y + 1)) {
                    for (nx in max(0, x - 1)..min(width - 1, x + 1)) {
                        samples++
                        if (sky[ny * width + nx]) sum += FULL
                    }
                }
                mask[y * width + x] = (sum / max(1, samples)).toByte()
            }
        }
        return MaskField(mask, width, height)
    }

    private inline fun forNeighbours(index: Int, width: Int, height: Int, action: (Int) -> Unit) {
        val x = index % width
        val y = index / width
        if (x > 0) action(index - 1)
        if (x < width - 1) action(index + 1)
        if (y > 0) action(index - width)
        if (y < height - 1) action(index + width)
    }
}
