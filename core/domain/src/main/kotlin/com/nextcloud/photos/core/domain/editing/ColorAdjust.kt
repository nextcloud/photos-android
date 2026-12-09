/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The colour and tone adjustments of a recipe (docs/EDIT-FORMAT.md §4.1 step 4, §4.2) as numbers a renderer uses, and
 * the reference arithmetic for one pixel. The GPU shader (AGSL) and the CPU renderer of core/editing do exactly this;
 * golden tests compare both with [apply].
 *
 * The iOS app renders with Core Image; these are the approximations EDIT-FORMAT §4.2 asks for, in its order:
 * 1. **exposure**: linear RGB × 2^ev (`CIExposureAdjust`);
 * 2. **saturation, brightness, contrast** on sRGB values (`CIColorControls`): mix with the Rec. 709 luma, add, then
 *    stretch around mid grey;
 * 3. **highlights, shadows**: a tone curve on the luma, applied as a scale of the colour (`CIHighlightShadowAdjust`
 *    without its local contrast): shadows lift (or deepen) the dark tones, highlights below 1 pull the bright
 *    tones down;
 * 4. **vibrance**: saturation that spares colours that are saturated already (`CIVibrance`);
 * 5. **warmth, tint**: a white-balance shift in linear RGB (`CITemperatureAndTint` from 6500 K, 0 to
 *    6500 − warmth × 2000 K, tint × 50), von Kries scaling of the whites of both, keeping the luminance.
 */
data class ColorAdjust(
    val exposureGain: Double = 1.0,
    val brightness: Double = 0.0,
    val contrast: Double = 1.0,
    val saturation: Double = 1.0,
    /** How much the bright tones come down: 1 − `highlights` (0 unchanged). */
    val highlights: Double = 0.0,
    val shadows: Double = 0.0,
    val vibrance: Double = 0.0,
    /** Linear-RGB gains of the white balance. */
    val whiteBalance: Triple<Double, Double, Double> = Triple(1.0, 1.0, 1.0),
) {
    val isIdentity: Boolean get() = this == ColorAdjust()

    /** One pixel, sRGB values 0…1 in, sRGB values 0…1 out. */
    fun apply(red: Double, green: Double, blue: Double): Triple<Double, Double, Double> {
        var r = red
        var g = green
        var b = blue
        if (exposureGain != 1.0) {
            r = linearToSrgb(srgbToLinear(r) * exposureGain)
            g = linearToSrgb(srgbToLinear(g) * exposureGain)
            b = linearToSrgb(srgbToLinear(b) * exposureGain)
        }
        // Saturation, brightness, contrast (CIColorControls).
        val luma = LUMA_R * r + LUMA_G * g + LUMA_B * b
        r = ((luma + (r - luma) * saturation + brightness) - MID_GREY) * contrast + MID_GREY
        g = ((luma + (g - luma) * saturation + brightness) - MID_GREY) * contrast + MID_GREY
        b = ((luma + (b - luma) * saturation + brightness) - MID_GREY) * contrast + MID_GREY
        if (highlights != 0.0 || shadows != 0.0) {
            val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
            val toned = toneLuma(y)
            if (y > DARKEST) {
                val scale = toned / y
                r *= scale
                g *= scale
                b *= scale
            } else {
                r += toned - y
                g += toned - y
                b += toned - y
            }
        }
        if (vibrance != 0.0) {
            val chroma = (max(r, max(g, b)) - min(r, min(g, b))).coerceIn(0.0, 1.0)
            val amount = 1 + vibrance * (1 - chroma)
            val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
            r = y + (r - y) * amount
            g = y + (g - y) * amount
            b = y + (b - y) * amount
        }
        val (gainR, gainG, gainB) = whiteBalance
        if (gainR != 1.0 || gainG != 1.0 || gainB != 1.0) {
            r = linearToSrgb(srgbToLinear(r) * gainR)
            g = linearToSrgb(srgbToLinear(g) * gainG)
            b = linearToSrgb(srgbToLinear(b) * gainB)
        }
        return Triple(r.coerceIn(0.0, 1.0), g.coerceIn(0.0, 1.0), b.coerceIn(0.0, 1.0))
    }

    /** The luma after shadows, then highlights (each weight on the luma clamped to 0…1). */
    fun toneLuma(luma: Double): Double {
        val s = luma.coerceIn(0.0, 1.0)
        val lifted = luma + shadows * SHADOW_STRENGTH * s * (1 - s) * (1 - s)
        val h = lifted.coerceIn(0.0, 1.0)
        return lifted - highlights * HIGHLIGHT_STRENGTH * h * h * (1 - h)
    }

    companion object {
        /** Rec. 709 luma weights, as Core Image's colour controls. */
        const val LUMA_R = 0.2125
        const val LUMA_G = 0.7154
        const val LUMA_B = 0.0721
        const val MID_GREY = 0.5

        /** Largest lift of the shadows (at a luma of ⅓): 0.9 × 4/27 ≈ 0.13; the curve stays monotone. */
        const val SHADOW_STRENGTH = 0.9

        /** Largest pull of the highlights (at a luma of ⅔): 1.2 × 4/27 ≈ 0.18; the curve stays monotone. */
        const val HIGHLIGHT_STRENGTH = 1.2
        private const val DARKEST = 1e-4

        /** The white of the neutral and target temperature, as iOS `PhotoEditor.applyAdjustments`. */
        const val NEUTRAL_KELVIN = 6500.0
        const val WARMTH_KELVIN = 2000.0
        const val TINT_UNITS = 50.0

        /** Tint units of Core Image to Δuv off the Planckian locus (Adobe's scale: about 1/3000 per unit). */
        private const val TINT_DUV_PER_UNIT = 1.0 / 3000.0

        /** The numbers of [edits]' adjustments. */
        fun of(edits: PhotoEdits): ColorAdjust = ColorAdjust(
            exposureGain = 2.0.pow(edits[Adjustment.EXPOSURE]),
            brightness = edits[Adjustment.BRIGHTNESS],
            contrast = edits[Adjustment.CONTRAST],
            saturation = edits[Adjustment.SATURATION],
            highlights = 1 - edits[Adjustment.HIGHLIGHTS],
            shadows = edits[Adjustment.SHADOWS],
            vibrance = edits[Adjustment.VIBRANCE],
            whiteBalance = whiteBalance(edits[Adjustment.WARMTH], edits[Adjustment.TINT]),
        )

        /**
         * Linear-RGB gains that turn a picture lit by the neutral white (6500 K) into one under the target's white
         * (6500 − [warmth] × 2000 K, [tint] × 50 units towards magenta), keeping the luminance of grey.
         */
        fun whiteBalance(warmth: Double, tint: Double): Triple<Double, Double, Double> {
            if (warmth == 0.0 && tint == 0.0) return Triple(1.0, 1.0, 1.0)
            val neutral = whiteRgb(NEUTRAL_KELVIN, 0.0)
            val target = whiteRgb(NEUTRAL_KELVIN - warmth * WARMTH_KELVIN, tint * TINT_UNITS)
            val r = target[0] / neutral[0]
            val g = target[1] / neutral[1]
            val b = target[2] / neutral[2]
            val luminance = LINEAR_LUMA_R * r + LINEAR_LUMA_G * g + LINEAR_LUMA_B * b
            return Triple(r / luminance, g / luminance, b / luminance)
        }

        /** Linear sRGB of the white of a black body at [kelvin], moved [tintUnits] towards magenta (Y = 1). */
        @Suppress("MagicNumber") // the CIE 1960 uv to xy formulas
        internal fun whiteRgb(kelvin: Double, tintUnits: Double): DoubleArray {
            val (u, v) = planckianUv(kelvin)
            var uu = u
            var vv = v
            if (tintUnits != 0.0) {
                // Off the locus at a right angle: positive tint is below it (magenta), negative above (green).
                val (u1, v1) = planckianUv(kelvin - 1)
                val (u2, v2) = planckianUv(kelvin + 1)
                val length = hypot(u2 - u1, v2 - v1)
                var nu = -(v2 - v1) / length
                var nv = (u2 - u1) / length
                if (nv > 0) {
                    nu = -nu
                    nv = -nv
                }
                val duv = abs(tintUnits) * TINT_DUV_PER_UNIT * if (tintUnits > 0) 1 else -1
                uu += nu * duv
                vv += nv * duv
            }
            val d = 2 * uu - 8 * vv + 4
            val x = 3 * uu / d
            val y = 2 * vv / d
            val bigX = x / y
            val bigZ = (1 - x - y) / y
            return doubleArrayOf(
                XYZ_R[0] * bigX + XYZ_R[1] + XYZ_R[2] * bigZ,
                XYZ_G[0] * bigX + XYZ_G[1] + XYZ_G[2] * bigZ,
                XYZ_B[0] * bigX + XYZ_B[1] + XYZ_B[2] * bigZ,
            )
        }

        /** CIE 1960 uv of the Planckian locus at [kelvin] (Kim et al. 2002 cubic fits, 1667…25000 K). */
        @Suppress("MagicNumber") // the published coefficients of the fit
        private fun planckianUv(kelvin: Double): Pair<Double, Double> {
            val t = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN)
            val t2 = t * t
            val t3 = t2 * t
            val x = if (t <= SPLIT_KELVIN) {
                -0.2661239e9 / t3 - 0.2343589e6 / t2 + 0.8776956e3 / t + 0.179910
            } else {
                -3.0258469e9 / t3 + 2.1070379e6 / t2 + 0.2226347e3 / t + 0.240390
            }
            val x2 = x * x
            val x3 = x2 * x
            val y = when {
                t <= LOW_SPLIT_KELVIN -> -1.1063814 * x3 - 1.34811020 * x2 + 2.18555832 * x - 0.20219683
                t <= SPLIT_KELVIN -> -0.9549476 * x3 - 1.37418593 * x2 + 2.09137015 * x - 0.16748867
                else -> 3.0817580 * x3 - 5.87338670 * x2 + 3.75112997 * x - 0.37001483
            }
            val d = -2 * x + 12 * y + 3
            return 4 * x / d to 6 * y / d
        }

        private const val MIN_KELVIN = 1667.0
        private const val MAX_KELVIN = 25000.0
        private const val LOW_SPLIT_KELVIN = 2222.0
        private const val SPLIT_KELVIN = 4000.0
        private const val LINEAR_LUMA_R = 0.2126
        private const val LINEAR_LUMA_G = 0.7152
        private const val LINEAR_LUMA_B = 0.0722
        private val XYZ_R = doubleArrayOf(3.2404542, -1.5371385, -0.4985314)
        private val XYZ_G = doubleArrayOf(-0.9692660, 1.8760108, 0.0415560)
        private val XYZ_B = doubleArrayOf(0.0556434, -0.2040259, 1.0572252)

        private const val SRGB_LINEAR_KNEE = 0.04045
        private const val SRGB_ENCODED_KNEE = 0.0031308
        private const val SRGB_SLOPE = 12.92
        private const val SRGB_OFFSET = 0.055
        private const val SRGB_SCALE = 1.055
        private const val SRGB_GAMMA = 2.4

        /** sRGB transfer function, mirrored for negative values (extended range, as Core Image). */
        fun srgbToLinear(value: Double): Double {
            val v = abs(value)
            val linear = if (v <= SRGB_LINEAR_KNEE) v / SRGB_SLOPE else ((v + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_GAMMA)
            return if (value < 0) -linear else linear
        }

        fun linearToSrgb(value: Double): Double {
            val v = abs(value)
            val encoded = if (v <=
                SRGB_ENCODED_KNEE
            ) {
                v * SRGB_SLOPE
            } else {
                SRGB_SCALE * v.pow(1 / SRGB_GAMMA) - SRGB_OFFSET
            }
            return if (value < 0) -encoded else encoded
        }
    }
}
