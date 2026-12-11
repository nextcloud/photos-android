/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Auto-enhance (`adjustments.autoEnhance`, EDIT-FORMAT §3.2 and §4.2: "the platform's auto-enhance, or skip"). The iOS
 * app applies Core Image's `autoAdjustmentFilters()`: a tone curve, vibrance and a highlight/shadow change worked out
 * from the picture. Android has no such filter, so this works out the same kinds of change from the picture's
 * histogram, gently:
 *
 * 1. **Levels**: the darkest and lightest 0.5 % of the luma become black and white (the black point moves at most to
 *    [MAX_BLACK], the white point at least to [MIN_WHITE], neither by less than [MIN_STRETCH]; a flat picture is not
 *    stretched);
 * 2. **midtones**: a gamma that moves the median halfway (in the logarithm) towards middle grey, within
 *    [MIN_GAMMA]…[MAX_GAMMA];
 * 3. **vibrance** for dull pictures: up to [MAX_VIBRANCE] when the mean chroma is below [DULL_CHROMA] (the vibrance of
 *    [ColorAdjust], which spares colours that are saturated already).
 *
 * The values are found on at most [SAMPLES] pixels spread over the whole picture, so a tile, the viewer and a file
 * saved at full size get (nearly) the same values.
 */
data class AutoEnhance(
    val black: Double = 0.0,
    val white: Double = 1.0,
    val gamma: Double = 1.0,
    val vibrance: Double = 0.0,
) {
    /** Changes nothing. */
    val isIdentity: Boolean get() = black == 0.0 && white == 1.0 && gamma == 1.0 && vibrance == 0.0

    /** The levels and midtones of one sRGB channel value (0…1). */
    fun tone(value: Double): Double {
        val stretched = ((value - black) / (white - black)).coerceIn(0.0, 1.0)
        return if (gamma == 1.0) stretched else stretched.pow(gamma)
    }

    /** [pixels] (ARGB) changed, as a new array; alpha is kept. */
    fun apply(pixels: IntArray): IntArray {
        if (isIdentity) return pixels
        val table = IntArray(LEVELS) { (tone(it / MAX_LEVEL) * MAX_LEVEL).roundToInt().coerceIn(0, LEVELS - 1) }
        return IntArray(pixels.size) { index ->
            val pixel = pixels[index]
            var r = table[(pixel shr RED_SHIFT) and MAX_CHANNEL] / MAX_LEVEL
            var g = table[(pixel shr GREEN_SHIFT) and MAX_CHANNEL] / MAX_LEVEL
            var b = table[pixel and MAX_CHANNEL] / MAX_LEVEL
            if (vibrance != 0.0) {
                val chroma = (max(r, max(g, b)) - min(r, min(g, b))).coerceIn(0.0, 1.0)
                val amount = 1 + vibrance * (1 - chroma)
                val y = ColorAdjust.LUMA_R * r + ColorAdjust.LUMA_G * g + ColorAdjust.LUMA_B * b
                r = y + (r - y) * amount
                g = y + (g - y) * amount
                b = y + (b - y) * amount
            }
            (pixel and ALPHA_MASK) or (channel(r) shl RED_SHIFT) or (channel(g) shl GREEN_SHIFT) or channel(b)
        }
    }

    @Suppress("MagicNumber") // the constants of the method described above
    companion object {
        /** At most this many pixels are looked at. */
        const val SAMPLES = 65_536

        /** The share of the darkest and lightest pixels that may clip. */
        const val CLIP = 0.005
        const val MAX_BLACK = 0.08
        const val MIN_WHITE = 0.85

        /** A picture whose luma spans less than this is not stretched (fog, a white wall). */
        const val MIN_SPAN = 0.2

        /** Ends closer than this to black or white are not moved. */
        const val MIN_STRETCH = 0.02
        const val MIN_GAMMA = 0.7
        const val MAX_GAMMA = 1.4
        const val DULL_CHROMA = 0.3
        const val MAX_VIBRANCE = 0.25

        private const val LEVELS = 256
        private const val MAX_LEVEL = 255.0
        private const val MAX_CHANNEL = 0xFF
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8
        private const val ALPHA_MASK = -0x1000000
        private const val MIDDLE_GREY = 0.5

        /** The values for the picture [pixels] (ARGB, [width] × [height]). */
        fun analyze(pixels: IntArray, width: Int, height: Int): AutoEnhance {
            val count = width * height
            if (count <= 0 || pixels.size < count) return AutoEnhance()
            val step = max(1, sqrt(count.toDouble() / SAMPLES).toInt())
            val histogram = IntArray(LEVELS)
            var chroma = 0.0
            var samples = 0
            for (y in 0 until height step step) {
                for (x in 0 until width step step) {
                    val pixel = pixels[y * width + x]
                    val r = (pixel shr RED_SHIFT) and MAX_CHANNEL
                    val g = (pixel shr GREEN_SHIFT) and MAX_CHANNEL
                    val b = pixel and MAX_CHANNEL
                    val luma = ColorAdjust.LUMA_R * r + ColorAdjust.LUMA_G * g + ColorAdjust.LUMA_B * b
                    histogram[luma.roundToInt().coerceIn(0, LEVELS - 1)]++
                    chroma += (max(r, max(g, b)) - min(r, min(g, b))) / MAX_LEVEL
                    samples++
                }
            }
            val low = percentile(histogram, samples, CLIP)
            val high = percentile(histogram, samples, 1 - CLIP)
            val median = percentile(histogram, samples, MIDDLE_GREY)
            var black = min(low, MAX_BLACK)
            var white = max(high, MIN_WHITE)
            // Hardly any room to stretch: leave the ends alone.
            if (black < MIN_STRETCH) black = 0.0
            if (white > 1 - MIN_STRETCH) white = 1.0
            if (high - low < MIN_SPAN) {
                black = 0.0
                white = 1.0
            }
            val stretched = ((median - black) / (white - black)).coerceIn(0.0, 1.0)
            val gamma = if (stretched <= 0.01 || stretched >= 0.99) {
                1.0
            } else {
                // Halfway in the logarithm: the median moves towards middle grey, not all the way.
                sqrt(ln(MIDDLE_GREY) / ln(stretched)).coerceIn(MIN_GAMMA, MAX_GAMMA)
            }
            val vibrance = ((DULL_CHROMA - chroma / samples) * 1.0).coerceIn(0.0, MAX_VIBRANCE)
            return AutoEnhance(round(black), round(white), round(gamma), round(vibrance))
        }

        /** The luma (0…1) below which [share] of the [total] samples lie. */
        private fun percentile(histogram: IntArray, total: Int, share: Double): Double {
            val target = share * total
            var seen = 0
            histogram.forEachIndexed { level, n ->
                seen += n
                if (seen >= target && n > 0) return level / MAX_LEVEL
            }
            return 1.0
        }

        /** Two decimals, so a tile and a larger copy that differ a hair get the same values. */
        private fun round(value: Double) = (value * 100).roundToInt() / 100.0

        private fun channel(value: Double) = (value.coerceIn(0.0, 1.0) * MAX_LEVEL).roundToInt()
    }
}
