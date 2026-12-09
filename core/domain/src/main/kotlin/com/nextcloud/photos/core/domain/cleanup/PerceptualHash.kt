/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/** The two perceptual hashes of a photo: 64 bits each, stored in the library index. */
data class ShotHash(val difference: Long, val perceptual: Long)

/**
 * Perceptual hashes for "Similar shots" (SPEC §7.15): what Android compares where iOS compares Vision feature prints
 * (`Similarity.seriesThreshold`). Computed on this device from the small preview the grid already loads; nothing is
 * uploaded.
 *
 * - *dHash* (difference hash): the picture in 9 × 8 greys, one bit per neighbour pair (is the left one brighter).
 *   Follows the layout of light and dark; robust to exposure and compression.
 * - *pHash* (perceptual hash): the 8 × 8 lowest frequencies of the 32 × 32 picture's DCT, one bit per coefficient
 *   above their median. Robust to small shifts, blur and scaling.
 *
 * Two photos are shots of one scene when both hashes are close ([isAlike]): stricter than either alone, as Clean up
 * only offers photos for deletion that are clearly alike.
 */
object PerceptualHash {
    /** Hamming distance of the pHashes at and below which two photos may be one scene (of 64 bits). */
    const val SERIES_PERCEPTUAL_DISTANCE = 12

    /** Hamming distance of the dHashes at and below which two photos may be one scene (of 64 bits). */
    const val SERIES_DIFFERENCE_DISTANCE = 18

    private const val SIDE = 8
    private const val DCT_SIDE = 32

    fun of(picture: GreyPicture): ShotHash = ShotHash(difference(picture), perceptual(picture))

    /** Bits that differ between two hashes, 0 … 64. */
    fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Two photos look like shots of one scene (a burst, a retake). */
    fun isAlike(a: ShotHash, b: ShotHash): Boolean =
        distance(a.perceptual, b.perceptual) <= SERIES_PERCEPTUAL_DISTANCE &&
            distance(a.difference, b.difference) <= SERIES_DIFFERENCE_DISTANCE

    /** dHash: row by row, a bit set where a pixel is brighter than its right neighbour. */
    fun difference(picture: GreyPicture): Long {
        val small = picture.resized(SIDE + 1, SIDE)
        var hash = 0L
        var bit = 0
        for (y in 0 until SIDE) {
            for (x in 0 until SIDE) {
                val left = small.tones[y * (SIDE + 1) + x]
                val right = small.tones[y * (SIDE + 1) + x + 1]
                if (left > right) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    /** pHash: the low frequencies of the DCT, a bit set where a coefficient is above their median (DC left out). */
    fun perceptual(picture: GreyPicture): Long {
        val small = picture.resized(DCT_SIDE, DCT_SIDE)
        val coefficients = lowFrequencies(small.tones)
        val median = coefficients.drop(1).sorted().let { it[it.size / 2] }
        var hash = 0L
        coefficients.forEachIndexed { index, value -> if (value > median) hash = hash or (1L shl index) }
        return hash
    }

    /** The top-left [SIDE] × [SIDE] coefficients of the 2-D DCT-II of a [DCT_SIDE] × [DCT_SIDE] picture. */
    private fun lowFrequencies(tones: FloatArray): DoubleArray {
        val basis = Array(SIDE) { u ->
            DoubleArray(DCT_SIDE) { x -> cos((2 * x + 1) * u * PI / (2 * DCT_SIDE)) }
        }
        // Rows first: DCT_SIDE rows × SIDE frequencies.
        val rows = Array(DCT_SIDE) { y ->
            DoubleArray(SIDE) { u ->
                var sum = 0.0
                for (x in 0 until DCT_SIDE) sum += tones[y * DCT_SIDE + x] * basis[u][x]
                sum
            }
        }
        val result = DoubleArray(SIDE * SIDE)
        for (v in 0 until SIDE) {
            for (u in 0 until SIDE) {
                var sum = 0.0
                for (y in 0 until DCT_SIDE) sum += rows[y][u] * basis[v][y]
                result[v * SIDE + u] = sum * scale(u) * scale(v)
            }
        }
        return result
    }

    private fun scale(k: Int): Double = if (k == 0) sqrt(1.0 / DCT_SIDE) else sqrt(2.0 / DCT_SIDE)
}
