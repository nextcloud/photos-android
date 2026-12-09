/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The noise reduction, sharpness and vignette of a recipe (docs/EDIT-FORMAT.md §4.2, §4.3): the steps that look at a
 * pixel's neighbours. The iOS app uses Core Image's filters; these are the approximations EDIT-FORMAT asks for, and the
 * reference the GPU shaders are tested against. Pixels are ARGB ints (opaque or not, not premultiplied).
 */
@Suppress("TooManyFunctions") // the steps of three effects, each on its own
object SpatialEffects {
    /** Colour noise: blur radius at full strength as a fraction of the long edge (EDIT-FORMAT §4.3, 10 px on 4000). */
    const val COLOR_RADIUS = 0.0025

    /** Luminance noise: a neighbour counts while its luma differs by less than this × strength (`noiseLevel` × 2). */
    const val LUMA_THRESHOLD = 0.12

    /** Half the size of the luminance noise window: 5 × 5. */
    const val LUMA_WINDOW = 2

    /** How much the corners darken at a vignette of 1 (cos⁴ falloff), in linear light. */
    const val VIGNETTE_STRENGTH = 0.5

    /** Blur radii (in the blurred field's pixels) below this are not worth a smaller field. */
    private const val FIELD_SIGMA = 2.0

    /** Below this the colour blur changes nothing visible (as iOS, which skips radii < 0.5). */
    const val MIN_COLOR_RADIUS = 0.5

    private const val CHANNEL = 255.0
    private const val HALF = 0.5
    private const val EIGHTH_TURN = PI / 4
    private const val BYTE = 0xFF
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val ALPHA_SHIFT = 24
    private const val BOX_PASSES = 3
    private const val BOX_VARIANCE = 12.0

    /** W3C luminosity of the colour blend mode (as Core Image's `CIColorBlendMode` and Android's `BlendMode.COLOR`). */
    private const val BLEND_R = 0.3
    private const val BLEND_G = 0.59
    private const val BLEND_B = 0.11

    /**
     * The picture's colours blurred for the colour noise reduction: a smaller picture ([scale] source pixels per field
     * pixel), blurred, quantised to 8 bits so that the GPU (which samples it as a bitmap) and the CPU see the same
     * values.
     */
    class BlurField(val width: Int, val height: Int, val scale: Int, val pixels: IntArray) {
        /** The field's colour at the source pixel ([x], [y]), between its four nearest pixels (as linear filtering). */
        fun sample(x: Int, y: Int): Triple<Double, Double, Double> {
            val u = ((x + HALF) / scale - HALF).coerceIn(0.0, (width - 1).toDouble())
            val v = ((y + HALF) / scale - HALF).coerceIn(0.0, (height - 1).toDouble())
            val x0 = floor(u).toInt()
            val y0 = floor(v).toInt()
            val x1 = min(width - 1, x0 + 1)
            val y1 = min(height - 1, y0 + 1)
            val fx = u - x0
            val fy = v - y0
            fun channel(shift: Int): Double {
                fun at(px: Int, py: Int) = (pixels[py * width + px] shr shift and BYTE) / CHANNEL
                val top = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * fx
                val bottom = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * fx
                return top + (bottom - top) * fy
            }
            return Triple(channel(RED_SHIFT), channel(GREEN_SHIFT), channel(0))
        }
    }

    /** The colour blur radius of [strength] (0…1) on a picture of [width] × [height], in its pixels. */
    fun colorRadius(strength: Double, width: Int, height: Int): Double =
        strength.coerceIn(0.0, 1.0) * COLOR_RADIUS * max(width, height)

    /**
     * The blurred colours for a colour noise reduction of [radius] pixels (a Gaussian's sigma, edges clamped): averaged
     * down by a whole factor so that the radius is about [FIELD_SIGMA] field pixels, then three box blurs (a Gaussian's
     * close approximation). Null when the radius is too small to matter.
     */
    fun blurField(pixels: IntArray, width: Int, height: Int, radius: Double): BlurField? {
        if (radius < MIN_COLOR_RADIUS) return null
        val scale = max(1, floor(radius / FIELD_SIGMA).toInt())
        val fw = max(1, (width + scale - 1) / scale)
        val fh = max(1, (height + scale - 1) / scale)
        val r = DoubleArray(fw * fh)
        val g = DoubleArray(fw * fh)
        val b = DoubleArray(fw * fh)
        for (fy in 0 until fh) {
            for (fx in 0 until fw) {
                val i = fy * fw + fx
                val rows = fy * scale until min(height, (fy + 1) * scale)
                val columns = fx * scale until min(width, (fx + 1) * scale)
                r[i] = average(pixels, width, rows, columns, RED_SHIFT)
                g[i] = average(pixels, width, rows, columns, GREEN_SHIFT)
                b[i] = average(pixels, width, rows, columns, 0)
            }
        }
        // Three box blurs of width w have the variance of a Gaussian of sigma: 3 (w² − 1) / 12 = sigma².
        val sigma = radius / scale
        val box = max(0, ((sqrt(BOX_VARIANCE * sigma * sigma / BOX_PASSES + 1) - 1) / 2).roundToInt())
        for (channel in listOf(r, g, b)) {
            repeat(BOX_PASSES) {
                boxBlur(channel, fw, fh, box, horizontal = true)
                boxBlur(channel, fw, fh, box, horizontal = false)
            }
        }
        val out = IntArray(fw * fh) { i ->
            (BYTE shl ALPHA_SHIFT) or
                (r[i].roundToInt().coerceIn(0, BYTE) shl RED_SHIFT) or
                (g[i].roundToInt().coerceIn(0, BYTE) shl GREEN_SHIFT) or
                b[i].roundToInt().coerceIn(0, BYTE)
        }
        return BlurField(fw, fh, scale, out)
    }

    /** The average of one channel (by its [shift]) over a block of pixels. */
    private fun average(pixels: IntArray, width: Int, rows: IntRange, columns: IntRange, shift: Int): Double {
        var sum = 0.0
        for (y in rows) {
            for (x in columns) sum += pixels[y * width + x] shr shift and BYTE
        }
        return sum / (rows.count() * columns.count())
    }

    /** A box blur of radius [radius] along rows or columns, edges clamped. */
    private fun boxBlur(values: DoubleArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        if (radius <= 0) return
        val length = if (horizontal) width else height
        val lines = if (horizontal) height else width
        val line = DoubleArray(length)
        val size = 2 * radius + 1
        for (l in 0 until lines) {
            for (i in 0 until length) line[i] = values[if (horizontal) l * width + i else i * width + l]
            var sum = 0.0
            for (k in -radius..radius) sum += line[k.coerceIn(0, length - 1)]
            for (i in 0 until length) {
                values[if (horizontal) l * width + i else i * width + l] = sum / size
                sum += line[(i + radius + 1).coerceIn(0, length - 1)] - line[(i - radius).coerceIn(0, length - 1)]
            }
        }
    }

    /**
     * The W3C colour blend: the hue and saturation of [source] with the luminosity of [backdrop] (`SetLum` with
     * `ClipColor`), as `CIColorBlendMode`.
     */
    fun colorBlend(
        source: Triple<Double, Double, Double>,
        backdrop: Triple<Double, Double, Double>,
    ): Triple<Double, Double, Double> {
        val (sr, sg, sb) = source
        val target = BLEND_R * backdrop.first + BLEND_G * backdrop.second + BLEND_B * backdrop.third
        val d = target - (BLEND_R * sr + BLEND_G * sg + BLEND_B * sb)
        var r = sr + d
        var g = sg + d
        var b = sb + d
        val l = BLEND_R * r + BLEND_G * g + BLEND_B * b
        val n = min(r, min(g, b))
        val x = max(r, max(g, b))
        if (n < 0) {
            r = l + (r - l) * l / (l - n)
            g = l + (g - l) * l / (l - n)
            b = l + (b - l) * l / (l - n)
        }
        if (x > 1) {
            r = l + (r - l) * (1 - l) / (x - l)
            g = l + (g - l) * (1 - l) / (x - l)
            b = l + (b - l) * (1 - l) / (x - l)
        }
        return Triple(r.coerceIn(0.0, 1.0), g.coerceIn(0.0, 1.0), b.coerceIn(0.0, 1.0))
    }

    /**
     * Noise reduction (EDIT-FORMAT §4.3): colour first ([field] of [blurField]: hue and saturation from the blurred
     * picture, luminosity from the picture), then luminance: each pixel's luma moves to the average of the lumas of its
     * 5 × 5 neighbours that differ by less than the threshold (weighted by how close they are), so edges stay. A new
     * array; [pixels] stays.
     */
    fun denoise(pixels: IntArray, width: Int, height: Int, luminance: Double, field: BlurField?): IntArray {
        val threshold = luminance.coerceIn(0.0, 1.0) * LUMA_THRESHOLD
        val lumas = if (threshold > 0) DoubleArray(pixels.size) { luma(pixels[it]) } else null
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = pixels[index]
                var color = Triple(red(pixel), green(pixel), blue(pixel))
                if (field != null) color = colorBlend(field.sample(x, y), color)
                if (lumas != null) {
                    val center = lumas[index]
                    val smooth = smoothLuma(lumas, width, height, x, y, center, threshold)
                    val delta = smooth - center
                    color = Triple(color.first + delta, color.second + delta, color.third + delta)
                }
                out[index] = pack(pixel, color)
            }
        }
        return out
    }

    /** The weighted average of the lumas around ([x], [y]) within [threshold] of [center]. */
    fun smoothLuma(
        lumas: DoubleArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        center: Double,
        threshold: Double,
    ): Double {
        var sum = 0.0
        var weights = 0.0
        for (dy in -LUMA_WINDOW..LUMA_WINDOW) {
            val py = (y + dy).coerceIn(0, height - 1)
            for (dx in -LUMA_WINDOW..LUMA_WINDOW) {
                val px = (x + dx).coerceIn(0, width - 1)
                val value = lumas[py * width + px]
                val weight = max(0.0, 1 - abs(value - center) / threshold)
                sum += weight * value
                weights += weight
            }
        }
        return sum / weights
    }

    /** Where the vignette is centred and how far its corners are: the picture's middle and half its diagonal. */
    data class Vignette(val centerX: Double, val centerY: Double, val radius: Double) {
        companion object {
            fun of(width: Int, height: Int) =
                Vignette(width / 2.0, height / 2.0, hypot(width.toDouble(), height.toDouble()) / 2)
        }
    }

    /** The darkening of a vignette of [amount] (0…2) at [distance] (0 middle, 1 corner) from the middle: a factor. */
    fun vignetteFactor(amount: Double, distance: Double): Double {
        val c = cos(distance.coerceIn(0.0, 1.0) * EIGHTH_TURN)
        return 1 - amount * VIGNETTE_STRENGTH * (1 - c * c * c * c)
    }

    /**
     * Sharpness, then vignette (EDIT-FORMAT §4.1 step 8): an unsharp mask on the luma (`CISharpenLuminance`: the
     * difference to a 3 × 3 blur, times [sharpness], added to each channel), then the corners darkened in linear light
     * by [vignetteFactor] around [vignette] (`CIVignette`). A new array; [pixels] stays.
     */
    fun detail(
        pixels: IntArray,
        width: Int,
        height: Int,
        sharpness: Double,
        vignette: Double,
        center: Vignette = Vignette.of(width, height),
    ): IntArray {
        val lumas = if (sharpness > 0) DoubleArray(pixels.size) { luma(pixels[it]) } else null
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = pixels[index]
                var r = red(pixel)
                var g = green(pixel)
                var b = blue(pixel)
                if (lumas != null) {
                    val delta = sharpness * (lumas[index] - blurredLuma(lumas, width, height, x, y))
                    r += delta
                    g += delta
                    b += delta
                }
                if (vignette > 0) {
                    val distance = hypot(x + HALF - center.centerX, y + HALF - center.centerY) / center.radius
                    val factor = vignetteFactor(vignette, distance)
                    r = ColorAdjust.linearToSrgb(ColorAdjust.srgbToLinear(r.coerceIn(0.0, 1.0)) * factor)
                    g = ColorAdjust.linearToSrgb(ColorAdjust.srgbToLinear(g.coerceIn(0.0, 1.0)) * factor)
                    b = ColorAdjust.linearToSrgb(ColorAdjust.srgbToLinear(b.coerceIn(0.0, 1.0)) * factor)
                }
                out[index] = pack(pixel, Triple(r, g, b))
            }
        }
        return out
    }

    /** The 3 × 3 binomial blur (1 2 1) of the lumas at ([x], [y]), edges clamped. */
    internal fun blurredLuma(lumas: DoubleArray, width: Int, height: Int, x: Int, y: Int): Double {
        var sum = 0.0
        for (dy in -1..1) {
            val py = (y + dy).coerceIn(0, height - 1)
            val wy = if (dy == 0) 2 else 1
            for (dx in -1..1) {
                val px = (x + dx).coerceIn(0, width - 1)
                val wx = if (dx == 0) 2 else 1
                sum += wx * wy * lumas[py * width + px]
            }
        }
        return sum / BINOMIAL_SUM
    }

    private const val BINOMIAL_SUM = 16.0

    /** Rec. 709 luma of sRGB values (as the colour adjustments). */
    fun luma(pixel: Int): Double =
        ColorAdjust.LUMA_R * red(pixel) + ColorAdjust.LUMA_G * green(pixel) + ColorAdjust.LUMA_B * blue(pixel)

    private fun red(pixel: Int) = (pixel shr RED_SHIFT and BYTE) / CHANNEL
    private fun green(pixel: Int) = (pixel shr GREEN_SHIFT and BYTE) / CHANNEL
    private fun blue(pixel: Int) = (pixel and BYTE) / CHANNEL

    private fun pack(pixel: Int, color: Triple<Double, Double, Double>): Int =
        (pixel ushr ALPHA_SHIFT shl ALPHA_SHIFT) or
            ((color.first.coerceIn(0.0, 1.0) * CHANNEL).roundToInt() shl RED_SHIFT) or
            ((color.second.coerceIn(0.0, 1.0) * CHANNEL).roundToInt() shl GREEN_SHIFT) or
            (color.third.coerceIn(0.0, 1.0) * CHANNEL).roundToInt()
}
