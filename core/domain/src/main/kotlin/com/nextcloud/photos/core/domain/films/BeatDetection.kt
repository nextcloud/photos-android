/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
@file:Suppress("MagicNumber")

package com.nextcloud.photos.core.domain.films

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Finds the tempo and the beat of music on the device (as photos-apple `BeatDetection`), so a memory film can cut on
 * the beat of the user's own music: the loudness in short windows, how sharply it rises (onsets), the period at which
 * onsets repeat best (autocorrelation with a mild preference for 120 BPM), and the offset at which a grid of that
 * period hits the most onsets. Music without a clear beat gives null: the film keeps its steady rhythm.
 */
object BeatDetection {
    /** Samples per analysis window: about 23 ms at 11 025 Hz. */
    const val WINDOW = 256

    /** Tempos considered, beats per minute. */
    val TEMPO_RANGE = 60.0..190.0

    /** The onsets must repeat at the beat this clearly (correlation coefficient) to count. */
    const val MINIMUM_CORRELATION = 0.2

    /** The rhythm of mono [samples], or null without a clear beat. */
    fun rhythm(samples: FloatArray, sampleRate: Double): FilmRhythm? {
        val envelope = onsetEnvelope(samples)
        val rate = sampleRate / WINDOW
        if (envelope.size <= (rate * 4).toInt()) return null
        val coarse = period(envelope, rate) ?: return null
        // A grid a little too slow or fast drifts off the music: the period is refined together with the offset.
        var bestPeriod = coarse
        var bestOffset = 0.0
        var bestScore = -1.0
        for (step in -30..30) {
            val candidate = coarse * (1 + step * 0.001)
            val (offset, score) = phase(envelope, candidate)
            if (score > bestScore) {
                bestPeriod = candidate
                bestOffset = offset
                bestScore = score
            }
        }
        return FilmRhythm(bestPeriod / rate, bestOffset / rate, true)
    }

    /** How sharply the loudness rises at each window: positive change of log energy, minus its local average. */
    fun onsetEnvelope(samples: FloatArray): DoubleArray {
        val count = samples.size / WINDOW
        if (count <= 2) return DoubleArray(0)
        val energies = DoubleArray(count)
        var previous = 0f
        for (index in 0 until count) {
            var sum = 0.0
            val base = index * WINDOW
            for (offset in 0 until WINDOW) {
                val sample = samples[base + offset]
                // A first difference (pre-emphasis) brings out attacks over sustained low notes.
                val emphasised = (sample - 0.97f * previous).toDouble()
                previous = sample
                sum += emphasised * emphasised
            }
            energies[index] = ln(1e-9 + sum / WINDOW)
        }
        val flux = DoubleArray(count)
        for (index in 1 until count) flux[index] = max(0.0, energies[index] - energies[index - 1])
        // Subtract the average of the surrounding half second, so only sudden rises remain.
        val half = 10
        val result = DoubleArray(count)
        var running = (0..min(count - 1, half)).sumOf { flux[it] }
        var lower = 0
        var upper = min(count - 1, half)
        for (index in 0 until count) {
            val wantedUpper = min(count - 1, index + half)
            while (upper < wantedUpper) {
                upper++
                running += flux[upper]
            }
            val wantedLower = max(0, index - half)
            while (lower < wantedLower) {
                running -= flux[lower]
                lower++
            }
            result[index] = max(0.0, flux[index] - running / (upper - lower + 1))
        }
        return result
    }

    /** The beat period in windows (fractional), or null when no period stands out. */
    @Suppress("ReturnCount")
    private fun period(envelope: DoubleArray, rate: Double): Double? {
        val shortest = floor(60 / TEMPO_RANGE.endInclusive * rate).toInt()
        val longest = ceil(60 / TEMPO_RANGE.start * rate).toInt()
        if (longest * 2 >= envelope.size || shortest <= 1) return null
        val mean = envelope.average()
        val centred = DoubleArray(envelope.size) { envelope[it] - mean }
        val variance = centred.sumOf { it * it } / centred.size
        if (variance <= 0) return null
        fun correlation(lag: Int): Double {
            var sum = 0.0
            for (index in 0 until centred.size - lag) sum += centred[index] * centred[index + lag]
            return sum / (centred.size - lag) / variance
        }
        val byLag = (shortest..longest * 2).associateWith(::correlation)
        val best = (shortest..longest).maxBy { lag ->
            val tempo = 60 * rate / lag
            // A log-normal preference around 120 BPM, and the double period must agree (a real beat repeats).
            val preference = exp(-0.5 * log2(tempo / 120).pow(2))
            (byLag.getValue(lag) + 0.5 * (byLag[lag * 2] ?: 0.0)) * preference
        }
        val centre = byLag.getValue(best)
        if (centre < MINIMUM_CORRELATION) return null
        // Parabolic interpolation between the neighbouring lags for a period finer than one window.
        val left = byLag[best - 1] ?: return best.toDouble()
        val right = byLag[best + 1] ?: return best.toDouble()
        val denominator = left - 2 * centre + right
        val shift = if (denominator == 0.0) 0.0 else 0.5 * (left - right) / denominator
        return best + shift.coerceIn(-0.5, 0.5)
    }

    /** The offset (windows) of the beat grid that hits the strongest onsets, and the mean onset strength on it. */
    private fun phase(envelope: DoubleArray, period: Double): Pair<Double, Double> {
        val steps = 4
        var bestOffset = 0.0
        var bestScore = -1.0
        for (candidate in 0 until (period * steps).toInt()) {
            val offset = candidate.toDouble() / steps
            var score = 0.0
            var hits = 0
            var position = offset
            while (position < envelope.size - 1) {
                val nearest = position.roundToInt()
                score += maxOf(
                    envelope[nearest],
                    envelope[max(0, nearest - 1)] * 0.5,
                    envelope[min(envelope.size - 1, nearest + 1)] * 0.5,
                )
                hits++
                position += period
            }
            val mean = if (hits > 0) score / hits else 0.0
            if (mean > bestScore) {
                bestOffset = offset
                bestScore = mean
            }
        }
        return bestOffset to bestScore
    }
}
