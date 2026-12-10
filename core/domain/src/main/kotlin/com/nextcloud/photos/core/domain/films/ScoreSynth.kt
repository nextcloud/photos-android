/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
@file:Suppress("MagicNumber")

package com.nextcloud.photos.core.domain.films

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Plays a film style's score ([FilmScore]) into sound on the device (as photos-apple `ScoreSynth`): soft pads, a
 * plucked string, bass, an organ with a tape wobble, drums made of noise and a falling sine, and a little room
 * reverb. The loop's end rings over into its start, so it repeats without a seam. Deterministic: every device makes
 * the same music for the same style. Pure Kotlin; the app writes it as a WAV file ([wav]) once and plays that.
 */
@Suppress("TooManyFunctions") // one per instrument, as photos-apple
object ScoreSynth {
    const val SAMPLE_RATE = 32_000

    /** The format version of the files: change it when the music changes, so old files are made again. */
    const val VERSION = 1

    private const val RATE = SAMPLE_RATE.toDouble()
    private const val TAIL_SECONDS = 4

    /** Stereo samples (left, right), one loop long. */
    class Stereo(val left: FloatArray, val right: FloatArray)

    /** The score as stereo samples, one loop long. */
    fun render(score: FilmScore): Stereo {
        val loop = (score.length * RATE).roundToInt()
        val tail = TAIL_SECONDS * SAMPLE_RATE
        val dry = FloatArray(loop + tail)
        val random = Noise(seed(score.mood.id))
        for (note in score.notes) {
            val start = (note.start * RATE).toInt()
            when (note.instrument) {
                FilmScore.Instrument.PAD -> pad(note, start, dry)
                FilmScore.Instrument.PLUCK -> pluck(note, start, dry, random)
                FilmScore.Instrument.BASS -> bass(note, start, dry)
                FilmScore.Instrument.ORGAN -> organ(note, start, dry)
                FilmScore.Instrument.KICK -> kick(note, start, dry)
                FilmScore.Instrument.HAT, FilmScore.Instrument.SHAKER -> noiseHit(note, start, dry, random)
            }
        }
        if (score.mood == FilmScore.Mood.HOME_MOVIE) lowPass(dry, 4200.0)
        val (wetLeft, wetRight) = reverb(dry, wetness(score.mood))
        // The loop's end rings over into its start.
        for (index in 0 until tail) {
            wetLeft[index] += wetLeft[loop + index]
            wetRight[index] += wetRight[loop + index]
        }
        val left = wetLeft.copyOf(loop)
        val right = wetRight.copyOf(loop)
        master(left, right)
        return Stereo(left, right)
    }

    /** The seed of a mood's noise: its name folded as iOS does (× 31 + character, 32 bits). */
    private fun seed(id: String): Long {
        var value = 7L
        for (char in id) value = (value * 31 + char.code) and 0xFFFF_FFFFL
        return value
    }

    private fun wetness(mood: FilmScore.Mood): Float = when (mood) {
        FilmScore.Mood.AMBIENT -> 0.5f
        FilmScore.Mood.NOSTALGIC -> 0.38f
        FilmScore.Mood.CINEMATIC -> 0.32f
        FilmScore.Mood.HOME_MOVIE -> 0.2f
        FilmScore.Mood.UPBEAT -> 0.14f
    }

    /** Attack, sustain until [length], release; 0 outside. */
    private fun envelope(t: Double, length: Double, attack: Double, release: Double): Double = when {
        t < 0 -> 0.0
        t < attack -> t / attack
        t < length -> 1.0
        t - length < release -> 1 - (t - length) / release
        else -> 0.0
    }

    private const val TABLE_SIZE = 2048

    /** A band-limited sawtooth-like wave (first harmonics, softly falling): warm, never harsh. */
    private val warmTable: FloatArray by lazy {
        FloatArray(TABLE_SIZE) { index ->
            val phase = index.toDouble() / TABLE_SIZE * 2 * PI
            var value = 0.0
            for (harmonic in 1..7) {
                value += sin(phase * harmonic) / (harmonic * harmonic) * if (harmonic == 1) 1.0 else 1.6
            }
            (value * 0.7).toFloat()
        }
    }

    private fun pad(note: FilmScore.Note, start: Int, out: FloatArray) {
        val attack = min(1.2, note.length * 0.35)
        val release = 1.6
        val count = ((note.length + release) * RATE).toInt()
        val base = FilmScore.frequency(note.pitch)
        val table = warmTable
        val size = TABLE_SIZE.toDouble()
        // Three slightly detuned voices: a slow chorus.
        for (detune in doubleArrayOf(-0.004, 0.0, 0.0045)) {
            val step = base * (1 + detune) / RATE * size
            var phase = (abs(detune) * 997) % size
            var filtered = 0.0
            val gain = note.velocity * 0.07
            for (index in 0 until count) {
                val target = start + index
                if (target >= out.size) break
                val sample = table[phase.toInt() and (TABLE_SIZE - 1)].toDouble()
                phase += step
                if (phase >= size) phase -= size
                // One-pole low-pass: a soft, dark pad.
                filtered += (sample - filtered) * 0.18
                val t = index / RATE
                out[target] += (filtered * gain * envelope(t, note.length, attack, release)).toFloat()
            }
        }
    }

    /** A plucked string (Karplus–Strong): a burst of noise in a delay line one period long, softened each pass. */
    private fun pluck(note: FilmScore.Note, start: Int, out: FloatArray, random: Noise) {
        val period = max(2, (RATE / FilmScore.frequency(note.pitch)).roundToInt())
        val line = FloatArray(period) { (random.next() * 2 - 1).toFloat() }
        for (index in 1 until period) line[index] = (line[index] + line[index - 1]) * 0.5f
        val ring = min(note.length + 1.6, 3.5)
        val count = (ring * RATE).toInt()
        val gain = (note.velocity * 0.32).toFloat()
        var position = 0
        for (index in 0 until count) {
            val target = start + index
            if (target >= out.size) break
            val next = (position + 1) % period
            val value = line[position]
            line[position] = (value + line[next]) * 0.4985f
            position = next
            // Fades out over the last 0.3 s.
            val left = (count - index) / RATE
            out[target] += value * gain * min(1.0, left / 0.3).toFloat()
        }
    }

    private fun bass(note: FilmScore.Note, start: Int, out: FloatArray) {
        val frequency = FilmScore.frequency(note.pitch)
        val count = ((note.length + 0.25) * RATE).toInt()
        val gain = note.velocity * 0.3
        for (index in 0 until count) {
            val target = start + index
            if (target >= out.size) break
            val t = index / RATE
            val phase = 2 * PI * frequency * t
            val tone = sin(phase) + 0.25 * sin(2 * phase)
            val decay = 0.75 + 0.25 * exp(-t * 6)
            out[target] += (tone * gain * decay * envelope(t, note.length, 0.012, 0.2)).toFloat()
        }
    }

    /** Drawbar organ with vibrato and a slow tape wobble. */
    private fun organ(note: FilmScore.Note, start: Int, out: FloatArray) {
        val frequency = FilmScore.frequency(note.pitch)
        val count = ((note.length + 0.15) * RATE).toInt()
        val gain = note.velocity * 0.1
        var phase = 0.0
        for (index in 0 until count) {
            val target = start + index
            if (target >= out.size) break
            // Film time, so the wobble runs on across notes.
            val time = target / RATE
            val wobble = 1 + 0.003 * sin(2 * PI * 5.2 * time) + 0.005 * sin(2 * PI * 0.45 * time)
            phase += 2 * PI * frequency * wobble / RATE
            val tone = 0.6 * sin(phase) + 0.3 * sin(2 * phase) + 0.15 * sin(3 * phase) + 0.08 * sin(4 * phase)
            val t = index / RATE
            out[target] += (tone * gain * envelope(t, note.length, 0.03, 0.12)).toFloat()
        }
    }

    private fun kick(note: FilmScore.Note, start: Int, out: FloatArray) {
        val count = (0.45 * RATE).toInt()
        var phase = 0.0
        for (index in 0 until count) {
            val target = start + index
            if (target >= out.size) break
            val t = index / RATE
            phase += 2 * PI * (48 + 95 * exp(-t / 0.035)) / RATE
            out[target] += (sin(phase) * exp(-t / 0.16) * note.velocity * 0.55).toFloat()
        }
    }

    /** Hi-hat and shaker: high-passed noise with a short decay (the shaker swells in a little). */
    private fun noiseHit(note: FilmScore.Note, start: Int, out: FloatArray, random: Noise) {
        val shaker = note.instrument == FilmScore.Instrument.SHAKER
        val decay = if (shaker) 0.05 else 0.028
        val count = (decay * 6 * RATE).toInt()
        var previous = 0.0
        for (index in 0 until count) {
            val target = start + index
            if (target >= out.size) break
            val t = index / RATE
            val white = random.next() * 2 - 1
            val high = white - previous
            previous = white
            val swell = if (shaker) min(1.0, t / 0.008) else 1.0
            val level = if (shaker) 0.09 else 0.12
            out[target] += (high * exp(-t / decay) * swell * note.velocity * level).toFloat()
        }
    }

    private fun lowPass(samples: FloatArray, cutoff: Double) {
        val alpha = (1 - exp(-2 * PI * cutoff / RATE)).toFloat()
        var state = 0f
        for (index in samples.indices) {
            state += (samples[index] - state) * alpha
            samples[index] = state
        }
    }

    private val COMBS = intArrayOf(1116, 1188, 1277, 1356)
    private val ALLPASSES = intArrayOf(556, 441)

    /** A small room (Freeverb-like: parallel combs, then all-passes), slightly different left and right. */
    private fun reverb(dry: FloatArray, wet: Float): Pair<FloatArray, FloatArray> {
        val left = room(dry, spread = 0)
        val right = room(dry, spread = 23)
        val dryGain = 1 - wet * 0.5f
        for (index in dry.indices) {
            left[index] = dry[index] * dryGain + left[index] * wet * 4
            right[index] = dry[index] * dryGain + right[index] * wet * 4
        }
        return left to right
    }

    private fun room(input: FloatArray, spread: Int): FloatArray {
        val scale = RATE / 44_100
        val out = FloatArray(input.size)
        for (comb in COMBS) {
            val length = max(1, ((comb + spread) * scale).toInt())
            val line = FloatArray(length)
            var position = 0
            var damped = 0f
            for (index in input.indices) {
                val delayed = line[position]
                damped = delayed * 0.7f + damped * 0.3f
                line[position] = input[index] * 0.015f + damped * 0.84f
                out[index] += delayed
                position++
                if (position == length) position = 0
            }
        }
        for (allpass in ALLPASSES) {
            val length = max(1, ((allpass + spread) * scale).toInt())
            val line = FloatArray(length)
            var position = 0
            for (index in out.indices) {
                val delayed = line[position]
                val value = out[index]
                line[position] = value + delayed * 0.5f
                out[index] = delayed - value
                position++
                if (position == length) position = 0
            }
        }
        return out
    }

    /** Soft saturation, then the loudest moment at −2 dB. */
    private fun master(left: FloatArray, right: FloatArray) {
        for (index in left.indices) {
            left[index] = tanh(left[index] * 1.2f)
            right[index] = tanh(right[index] * 1.2f)
        }
        var peak = 0f
        for (index in left.indices) peak = maxOf(peak, abs(left[index]), abs(right[index]))
        if (peak <= 0f) return
        val gain = 0.79f / peak
        for (index in left.indices) {
            left[index] *= gain
            right[index] *= gain
        }
    }

    /** A small deterministic noise source (SplitMix64). */
    private class Noise(private var state: Long) {
        fun next(): Double {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 11).toDouble() / (1L shl 53).toDouble()
        }
    }

    private const val WAV_HEADER = 44
    private const val PCM_MAX = 32_767f

    /** 16-bit stereo PCM in a WAV file. */
    fun wav(music: Stereo): ByteArray {
        val frames = music.left.size
        val data = frames * 4
        val buffer = ByteBuffer.allocate(WAV_HEADER + data).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(WAV_HEADER - 8 + data).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
        buffer.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 4).putShort(4).putShort(16)
        buffer.put("data".toByteArray()).putInt(data)
        for (index in 0 until frames) {
            buffer.putShort((music.left[index].coerceIn(-1f, 1f) * PCM_MAX).roundToInt().toShort())
            buffer.putShort((music.right[index].coerceIn(-1f, 1f) * PCM_MAX).roundToInt().toShort())
        }
        return buffer.array()
    }
}
