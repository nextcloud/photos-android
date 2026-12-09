/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A region of a picture in normalised coordinates (0 … 1), origin top left, as Android gives face boxes. */
data class PictureRegion(val x: Float, val y: Float, val width: Float, val height: Float) {
    companion object {
        val WHOLE = PictureRegion(0f, 0f, 1f, 1f)
    }
}

/** What the tones of a picture say about its exposure (as iOS `GreyPicture.exposure`). */
data class Exposure(val score: Float, val highlights: Float, val shadows: Float)

/**
 * A picture in grey (0 … 255 per pixel, row 0 at the top), to measure detail and exposure for the best shot and to
 * compute perceptual hashes (SPEC §7.15, as iOS `GreyPicture` in `BestShotAnalysis`). Pure Kotlin, so the same numbers
 * come out on every device and in tests.
 */
class GreyPicture(val width: Int, val height: Int, val tones: FloatArray) {
    init {
        require(width > 0 && height > 0 && tones.size == width * height) { "tones must be width × height" }
    }

    /** The picture scaled to [targetWidth] × [targetHeight] by averaging the pixels each new pixel covers. */
    fun resized(targetWidth: Int, targetHeight: Int): GreyPicture {
        val output = FloatArray(targetWidth * targetHeight)
        val scaleX = width.toFloat() / targetWidth
        val scaleY = height.toFloat() / targetHeight
        for (ty in 0 until targetHeight) {
            val y0 = ty * scaleY
            val y1 = (ty + 1) * scaleY
            for (tx in 0 until targetWidth) {
                val x0 = tx * scaleX
                val x1 = (tx + 1) * scaleX
                output[ty * targetWidth + tx] = average(x0, x1, y0, y1)
            }
        }
        return GreyPicture(targetWidth, targetHeight, output)
    }

    /** The picture scaled so its long edge is at most [longEdge] (never enlarged). */
    fun fitted(longEdge: Int): GreyPicture {
        val scale = min(1.0, longEdge.toDouble() / max(width, height))
        if (scale >= 1.0) return this
        return resized(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
    }

    /** The mean of the source area [x0, x1) × [y0, y1), weighting the pixels cut at its edges by their share. */
    private fun average(x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var sum = 0f
        var weight = 0f
        var y = floor(y0).toInt()
        while (y < y1 && y < height) {
            val wy = min(y + 1f, y1) - max(y.toFloat(), y0)
            var x = floor(x0).toInt()
            while (x < x1 && x < width) {
                val w = (min(x + 1f, x1) - max(x.toFloat(), x0)) * wy
                sum += tones[y * width + x] * w
                weight += w
                x++
            }
            y++
        }
        return if (weight > 0f) sum / weight else 0f
    }

    /** The Laplacian (4-neighbour) of the picture, 0 at the border. */
    fun laplacian(): FloatArray {
        val output = FloatArray(tones.size)
        if (width < MIN_SIDE || height < MIN_SIDE) return output
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val i = row + x
                output[i] = tones[i - width] + tones[i + width] + tones[i - 1] + tones[i + 1] - NEIGHBOURS * tones[i]
            }
        }
        return output
    }

    /**
     * log2(1 + 1024 × variance of [laplacian] / variance of the tones) inside [region]. Higher is sharper; dividing by
     * the tones' own spread makes it independent of brightness and contrast (as iOS).
     */
    @Suppress("ReturnCount") // empty regions and flat pictures have no detail
    fun sharpness(laplacian: FloatArray, region: PictureRegion = PictureRegion.WHOLE): Float {
        val left = max(0f, region.x)
        val top = max(0f, region.y)
        val right = min(1f, region.x + region.width)
        val bottom = min(1f, region.y + region.height)
        if (right <= left || bottom <= top) return 0f
        val x0 = max(1, (left * width).toInt())
        val x1 = min(width - 1, ceil(right * width).toInt())
        val y0 = max(1, (top * height).toInt())
        val y1 = min(height - 1, ceil(bottom * height).toInt())
        if (x1 - x0 < MIN_REGION || y1 - y0 < MIN_REGION) return 0f
        var sum = 0.0
        var squares = 0.0
        var toneSum = 0.0
        var toneSquares = 0.0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val i = y * width + x
                val value = laplacian[i].toDouble()
                sum += value
                squares += value * value
                val tone = tones[i].toDouble()
                toneSum += tone
                toneSquares += tone * tone
            }
        }
        val n = ((x1 - x0) * (y1 - y0)).toDouble()
        val mean = sum / n
        val variance = max(0.0, squares / n - mean * mean)
        val toneMean = toneSum / n
        val toneVariance = toneSquares / n - toneMean * toneMean
        if (toneVariance <= 1.0) return 0f
        return log2(1 + DETAIL_SCALE * variance / toneVariance).toFloat()
    }

    /** Clipping and where the tones sit. */
    fun exposure(): Exposure {
        val histogram = IntArray(LEVELS)
        for (tone in tones) histogram[tone.roundToInt().coerceIn(0, LEVELS - 1)]++
        return exposure(histogram)
    }

    companion object {
        /** Scales the ratio of Laplacian to tone variance (a few hundredths in a sharp photo) into a useful range. */
        const val DETAIL_SCALE = 1024.0
        private const val LEVELS = 256
        private const val MIN_SIDE = 3
        private const val MIN_REGION = 2
        private const val NEIGHBOURS = 4f

        // Exposure (as iOS): near white from 250, near black up to 5; a little clipping is fine (a sun, a jacket).
        private const val HIGHLIGHT_FROM = 250
        private const val SHADOW_TO = 5
        private const val HIGHLIGHT_ALLOWANCE = 0.02f
        private const val SHADOW_ALLOWANCE = 0.03f
        private const val CLIPPING_PENALTY = 3f
        private const val MID_TONE = 0.46f
        private const val MID_TONE_REACH = 0.15f
        private const val TONE_PENALTY = 2.5f
        private const val MAX_TONE = 255f

        // Rec. 601 luma, as a grey colour space draws a colour picture.
        private const val RED = 0.299f
        private const val GREEN = 0.587f
        private const val BLUE = 0.114f
        private const val BYTE = 0xFF
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8

        /** A grey picture of ARGB pixels (Android's `Bitmap.getPixels`). */
        fun fromArgb(width: Int, height: Int, argb: IntArray): GreyPicture {
            val tones = FloatArray(argb.size) { i ->
                val pixel = argb[i]
                RED * (pixel shr RED_SHIFT and BYTE) + GREEN * (pixel shr GREEN_SHIFT and BYTE) +
                    BLUE * (pixel and BYTE)
            }
            return GreyPicture(width, height, tones)
        }

        /**
         * 1: nothing blown out or crushed and the mean tone within reach of the middle; less for every share of
         * clipped pixels beyond a little and for a picture far too dark or bright (as iOS).
         */
        fun exposure(histogram: IntArray): Exposure {
            val total = max(histogram.sum(), 1).toFloat()
            val highlights = (HIGHLIGHT_FROM until histogram.size).sumOf { histogram[it] } / total
            val shadows = (0..SHADOW_TO).sumOf { histogram[it] } / total
            var weighted = 0f
            histogram.forEachIndexed { value, count -> weighted += value.toFloat() * count }
            val mean = weighted / total / MAX_TONE
            var score = 1f
            score -= CLIPPING_PENALTY * max(0f, highlights - HIGHLIGHT_ALLOWANCE)
            score -= CLIPPING_PENALTY * max(0f, shadows - SHADOW_ALLOWANCE)
            score -= TONE_PENALTY * max(0f, abs(mean - MID_TONE) - MID_TONE_REACH)
            return Exposure(score.coerceIn(0f, 1f), highlights, shadows)
        }

        private fun log2(value: Double): Double = ln(value) / ln(2.0)
    }
}
