/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A mask over a picture (docs/EDIT-FORMAT.md §4.6): [width] × [height] values, rows from the top, 0 (not covered) …
 * 255 (covered). It may be smaller than the picture it lies over: [sample] scales it to any size along its own edges
 * (bilinear, pixel centres), as the GPU samples it.
 */
class MaskField(val values: ByteArray, val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0 && values.size >= width * height) { "A mask needs its values" }
    }

    /** The value 0…1 at pixel ([x], [y]). */
    fun at(x: Int, y: Int): Double = (values[y * width + x].toInt() and BYTE) / CHANNEL

    /** The value 0…1 at the centre of pixel ([x], [y]) of a picture of [pictureWidth] × [pictureHeight]. */
    fun sample(x: Int, y: Int, pictureWidth: Int, pictureHeight: Int): Double {
        if (pictureWidth == width && pictureHeight == height) return at(x, y)
        val sx = ((x + HALF) * width / pictureWidth - HALF).coerceIn(0.0, width - 1.0)
        val sy = ((y + HALF) * height / pictureHeight - HALF).coerceIn(0.0, height - 1.0)
        val x0 = floor(sx).toInt()
        val y0 = floor(sy).toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val fx = sx - x0
        val fy = sy - y0
        val top = at(x0, y0) * (1 - fx) + at(x1, y0) * fx
        val bottom = at(x0, y1) * (1 - fx) + at(x1, y1) * fx
        return top * (1 - fy) + bottom * fy
    }

    /** Everything but this mask. */
    fun inverted(): MaskField =
        MaskField(ByteArray(width * height) { (BYTE - (values[it].toInt() and BYTE)).toByte() }, width, height)

    /** Covers nothing anywhere. */
    val isEmpty: Boolean get() = (0 until width * height).none { values[it].toInt() != 0 }

    companion object {
        private const val BYTE = 0xFF
        private const val CHANNEL = 255.0
        private const val HALF = 0.5

        /** The whole picture (the background of a photo without a subject). */
        val EVERYWHERE = MaskField(byteArrayOf(BYTE.toByte()), 1, 1)

        /** A mask of [values] 0…1, rows from the top. */
        fun of(values: FloatArray, width: Int, height: Int): MaskField = MaskField(
            ByteArray(width * height) { (values[it].coerceIn(0f, 1f) * BYTE).roundToInt().toByte() },
            width,
            height,
        )
    }
}

/**
 * Scales a mask found on a small copy of a picture up to the picture along the picture's own edges (EDIT-FORMAT §4.6:
 * "any guided/joint-bilateral upsampling works"; Apple: `CIEdgePreserveUpsampleFilter`, luma sigma 0.15): each pixel
 * is the mean of the small mask's 3 × 3 cells around it, weighted by their distance and by how much their brightness
 * differs from the pixel's (joint bilateral upsampling, Kopf et al. 2007).
 */
object MaskUpsampling {
    /** Spread of the distance weight, in cells of the small mask. */
    private const val SPATIAL_SIGMA = 1.0

    /** Spread of the brightness weight, in luma (as iOS's `lumaSigma`). */
    private const val LUMA_SIGMA = 0.15
    private const val LEVELS = 256
    private const val DISTANCE_STEPS = 64
    private const val MAX_DISTANCE = 8.0
    private const val HALF = 0.5
    private const val CHANNEL = 255.0
    private const val BYTE = 0xFF
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val TINY = 1e-6

    private val lumaWeights =
        DoubleArray(LEVELS) { exp(-(it / CHANNEL) * (it / CHANNEL) / (2 * LUMA_SIGMA * LUMA_SIGMA)) }
    private val distanceWeights = DoubleArray((MAX_DISTANCE * DISTANCE_STEPS).toInt() + 1) {
        exp(-(it.toDouble() / DISTANCE_STEPS) / (2 * SPATIAL_SIGMA * SPATIAL_SIGMA))
    }

    /** Rec. 601 luma 0…255 of packed ARGB [pixels] (the brightness the sky heuristic reads too). */
    fun lumas(pixels: IntArray): IntArray = IntArray(pixels.size) { luma(pixels[it]) }

    @Suppress("MagicNumber") // Rec. 601 weights in 1/1000
    private fun luma(pixel: Int): Int =
        ((pixel shr RED_SHIFT and BYTE) * 299 + (pixel shr GREEN_SHIFT and BYTE) * 587 + (pixel and BYTE) * 114) / 1000

    /**
     * [mask] (found on a picture whose lumas are [smallLumas], of the mask's size) over the picture of packed ARGB
     * [pixels], [width] × [height]: a mask of that size. [mask] itself when it has that size already.
     */
    @Suppress("NestedBlockDepth") // each pixel, each cell around it
    fun upsample(mask: MaskField, smallLumas: IntArray, pixels: IntArray, width: Int, height: Int): MaskField {
        if (mask.width == width && mask.height == height) return mask
        val out = ByteArray(width * height)
        val scaleX = mask.width.toDouble() / width
        val scaleY = mask.height.toDouble() / height
        for (y in 0 until height) {
            val sy = (y + HALF) * scaleY - HALF
            val cy = sy.roundToInt().coerceIn(0, mask.height - 1)
            for (x in 0 until width) {
                val sx = (x + HALF) * scaleX - HALF
                val cx = sx.roundToInt().coerceIn(0, mask.width - 1)
                val luma = luma(pixels[y * width + x])
                var sum = 0.0
                var weights = 0.0
                for (qy in maxOf(0, cy - 1)..minOf(mask.height - 1, cy + 1)) {
                    for (qx in maxOf(0, cx - 1)..minOf(mask.width - 1, cx + 1)) {
                        val distance = (qx - sx) * (qx - sx) + (qy - sy) * (qy - sy)
                        val step = (distance * DISTANCE_STEPS).toInt().coerceAtMost(distanceWeights.size - 1)
                        val index = qy * mask.width + qx
                        val difference = abs(luma - smallLumas[index])
                        val weight = distanceWeights[step] * lumaWeights[difference]
                        sum += weight * (mask.values[index].toInt() and BYTE)
                        weights += weight
                    }
                }
                val value = if (weights > TINY) sum / weights else mask.sample(x, y, width, height) * CHANNEL
                out[y * width + x] = value.roundToInt().coerceIn(0, BYTE).toByte()
            }
        }
        return MaskField(out, width, height)
    }
}
