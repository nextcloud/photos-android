/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

/** Synthetic grey pictures for the measuring and hashing tests (as iOS `BestShotMeasureTests.scene`). */
internal object TestScenes {
    private const val WIDTH = 1024
    private const val HEIGHT = 768

    /** A detailed scene: a gradient with large shapes (the layout) and many small ones (the detail). */
    fun scene(seed: Int = 3): GreyPicture {
        var state = (seed + 1).toULong() * 0x9E3779B97F4A7C15uL
        fun next(): Float {
            state = state * 6364136223846793005uL + 1442695040888963407uL
            return (state shr 11).toDouble().div((1uL shl 53).toDouble()).toFloat()
        }
        val tones = FloatArray(WIDTH * HEIGHT)
        val direction = next()
        for (y in 0 until HEIGHT) {
            for (x in 0 until WIDTH) {
                tones[y * WIDTH + x] = 60f + 120f * (direction * x / WIDTH + (1 - direction) * y / HEIGHT)
            }
        }
        repeat(12) { fill(tones, next(), next(), 120 + next() * 300, 120 + next() * 300, next() * 255f, next() > 0.5f) }
        repeat(400) { fill(tones, next(), next(), 4 + next() * 40, 4 + next() * 40, next() * 255f, next() > 0.5f) }
        return GreyPicture(WIDTH, HEIGHT, tones)
    }

    @Suppress("LongParameterList")
    private fun fill(tones: FloatArray, fx: Float, fy: Float, w: Float, h: Float, tone: Float, ellipse: Boolean) {
        val left = (fx * WIDTH).toInt()
        val top = (fy * HEIGHT).toInt()
        for (y in top until minOf(HEIGHT, top + h.toInt())) {
            for (x in left until minOf(WIDTH, left + w.toInt())) {
                val dx = (x - left - w / 2) / (w / 2)
                val dy = (y - top - h / 2) / (h / 2)
                if (!ellipse || dx * dx + dy * dy <= 1) tones[y * WIDTH + x] = tone
            }
        }
    }

    /** A box blur of [radius] pixels, horizontally then vertically. */
    @Suppress("NestedBlockDepth") // two plain passes
    fun blurred(picture: GreyPicture, radius: Int): GreyPicture {
        val w = picture.width
        val h = picture.height
        val pass = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                var n = 0
                for (k in -radius..radius) {
                    val xx = x + k
                    if (xx in 0 until w) {
                        sum += picture.tones[y * w + xx]
                        n++
                    }
                }
                pass[y * w + x] = sum / n
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                var n = 0
                for (k in -radius..radius) {
                    val yy = y + k
                    if (yy in 0 until h) {
                        sum += pass[yy * w + x]
                        n++
                    }
                }
                out[y * w + x] = sum / n
            }
        }
        return GreyPicture(w, h, out)
    }

    /** The picture moved by [dx], [dy] pixels (a hand moving between frames), the edge repeated. */
    fun shifted(picture: GreyPicture, dx: Int, dy: Int): GreyPicture {
        val w = picture.width
        val h = picture.height
        return GreyPicture(
            w,
            h,
            FloatArray(w * h) { i ->
                val x = (i % w - dx).coerceIn(0, w - 1)
                val y = (i / w - dy).coerceIn(0, h - 1)
                picture.tones[y * w + x]
            },
        )
    }

    fun brightened(picture: GreyPicture, by: Float): GreyPicture = GreyPicture(
        picture.width,
        picture.height,
        FloatArray(picture.tones.size) {
            (picture.tones[it] + by).coerceAtMost(255f)
        },
    )
}
