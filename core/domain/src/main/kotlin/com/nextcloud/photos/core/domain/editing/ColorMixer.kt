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

/** The eight colour ranges of the mixer by the hue at their centre, in degrees; the names are the recipe's keys. */
@Suppress("MagicNumber") // the hues of EDIT-FORMAT.md §4.5
enum class ColorBand(val key: String, val hue: Double) {
    RED("red", 0.0),
    ORANGE("orange", 30.0),
    YELLOW("yellow", 60.0),
    GREEN("green", 120.0),
    AQUA("aqua", 180.0),
    BLUE("blue", 225.0),
    PURPLE("purple", 270.0),
    MAGENTA("magenta", 315.0),
}

/** The change of one range; each value −1…1, 0 is unchanged. */
data class BandAdjustment(val hue: Double = 0.0, val saturation: Double = 0.0, val luminance: Double = 0.0) {
    val isIdentity: Boolean get() = hue == 0.0 && saturation == 0.0 && luminance == 0.0

    /** Values from a file: not finite is 0, the rest kept to −1…1. */
    fun clamped(): BandAdjustment {
        fun clamp(value: Double) = if (value.isFinite()) value.coerceIn(-1.0, 1.0) else 0.0
        return BandAdjustment(clamp(hue), clamp(saturation), clamp(luminance))
    }
}

/**
 * Hue, saturation and luminance of eight colour ranges (docs/EDIT-FORMAT.md §4.5, as iOS `ColorMixer`). [map] is the
 * formula; the renderers evaluate it per pixel.
 */
data class ColorMixer(val bands: Map<ColorBand, BandAdjustment> = emptyMap()) {
    operator fun get(band: ColorBand): BandAdjustment = bands[band] ?: BandAdjustment()

    /** The mixer with [band] changed to [adjustment] (an unchanged one is removed). */
    fun with(band: ColorBand, adjustment: BandAdjustment): ColorMixer =
        ColorMixer(if (adjustment.isIdentity) bands - band else bands + (band to adjustment))

    val isIdentity: Boolean get() = bands.values.all { it.isIdentity }

    /** Only the ranges that change something. */
    val normalized: ColorMixer get() = ColorMixer(bands.filterValues { !it.isIdentity })

    /** One colour (sRGB, 0…1) through the mixer. */
    fun map(red: Double, green: Double, blue: Double): Triple<Double, Double, Double> {
        val (hue, saturation, lightness) = hsl(red, green, blue)
        if (saturation <= GREY) return Triple(red, green, blue)
        var hueShift = 0.0
        var saturationChange = 0.0
        var luminanceChange = 0.0
        for ((band, weight) in weights(hue)) {
            if (weight <= 0) continue
            val adjustment = get(band)
            hueShift += weight * adjustment.hue
            saturationChange += weight * adjustment.saturation
            luminanceChange += weight * adjustment.luminance
        }
        val newHue = hue + hueShift * MAXIMUM_HUE_SHIFT
        val newSaturation = (saturation * (1 + saturationChange)).coerceIn(0.0, 1.0)
        // Weighted by the colour's saturation so greys stay grey; toward white or black by the room there is.
        val room = if (luminanceChange > 0) 1 - lightness else lightness
        val newLightness = (lightness + luminanceChange * LUMINANCE_STRENGTH * saturation * room).coerceIn(0.0, 1.0)
        return rgb(newHue, newSaturation, newLightness)
    }

    @Suppress("MagicNumber") // the HSL formulas
    companion object {
        /** How far a hue of ±1 turns the colour, in degrees. */
        const val MAXIMUM_HUE_SHIFT = 30.0
        const val LUMINANCE_STRENGTH = 0.5
        const val GREY = 0.0001
        private const val FULL_TURN = 360.0
        private const val SECTOR = 60.0

        /** How much of each range a hue (degrees) belongs to: the two neighbouring centres, weights adding up to 1. */
        fun weights(hue: Double): List<Pair<ColorBand, Double>> {
            val bands = ColorBand.entries
            val h = ((hue % FULL_TURN) + FULL_TURN) % FULL_TURN
            bands.forEachIndexed { index, band ->
                val next = bands[(index + 1) % bands.size]
                val start = band.hue
                val end = if (next.hue <= start) next.hue + FULL_TURN else next.hue
                val x = if (h < start) h + FULL_TURN else h
                if (x >= start && x < end) {
                    val t = (x - start) / (end - start)
                    return listOf(band to 1 - t, next to t)
                }
            }
            return listOf(ColorBand.RED to 1.0)
        }

        fun hsl(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
            val maximum = max(r, max(g, b))
            val minimum = min(r, min(g, b))
            val lightness = (maximum + minimum) / 2
            val delta = maximum - minimum
            if (delta <= 0) return Triple(0.0, 0.0, lightness)
            val saturation = delta / (1 - abs(2 * lightness - 1))
            var hue = when (maximum) {
                r -> ((g - b) / delta) % 6
                g -> (b - r) / delta + 2
                else -> (r - g) / delta + 4
            }
            hue *= SECTOR
            if (hue < 0) hue += FULL_TURN
            return Triple(hue, min(1.0, saturation), lightness)
        }

        fun rgb(hue: Double, saturation: Double, lightness: Double): Triple<Double, Double, Double> {
            val h = ((hue % FULL_TURN) + FULL_TURN) % FULL_TURN / SECTOR
            val chroma = (1 - abs(2 * lightness - 1)) * saturation
            val x = chroma * (1 - abs(h % 2 - 1))
            val m = lightness - chroma / 2
            val (r, g, b) = when {
                h < 1 -> Triple(chroma, x, 0.0)
                h < 2 -> Triple(x, chroma, 0.0)
                h < 3 -> Triple(0.0, chroma, x)
                h < 4 -> Triple(0.0, x, chroma)
                h < 5 -> Triple(x, 0.0, chroma)
                else -> Triple(chroma, 0.0, x)
            }
            return Triple((r + m).coerceIn(0.0, 1.0), (g + m).coerceIn(0.0, 1.0), (b + m).coerceIn(0.0, 1.0))
        }
    }
}
