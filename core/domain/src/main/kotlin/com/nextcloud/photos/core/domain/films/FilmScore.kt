/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
@file:Suppress("MagicNumber")

package com.nextcloud.photos.core.domain.films

import kotlin.math.pow

/**
 * The music of a film style (as photos-apple `FilmScore`, iOS §16.6), composed on the device: the app ships no
 * recordings (they would need licences), so each style has a short piece written by this code, in its own mood and
 * tempo, that loops seamlessly. Its tempo is known, so the film is cut to its beat exactly. [ScoreSynth] plays it.
 */
data class FilmScore(val mood: Mood, val tempo: Double, val bars: Int, val notes: List<Note>) {
    enum class Mood(val id: String) {
        /** Warm pads and a gentle plucked arpeggio, major, 70 BPM. */
        CINEMATIC("cinematic"),

        /** Drums, bass and bright plucked chords, 120 BPM. */
        UPBEAT("upbeat"),

        /** A sparse plucked melody over soft minor pads, 66 BPM. */
        NOSTALGIC("nostalgic"),

        /** A wobbly organ-like chord and a shaker, like a tape of the seventies, 96 BPM. */
        HOME_MOVIE("homeMovie"),

        /** Slow pads only, 54 BPM. */
        AMBIENT("ambient"),
    }

    enum class Instrument { PAD, PLUCK, BASS, ORGAN, KICK, HAT, SHAKER }

    /** A note: [start] and [length] in seconds from the loop's start, MIDI [pitch] (ignored for drums), [velocity]. */
    data class Note(
        val start: Double,
        val length: Double,
        val pitch: Int,
        val velocity: Double,
        val instrument: Instrument,
    )

    val beat: Double get() = 60 / tempo

    /** The loop's length in seconds. */
    val length: Double get() = bars * 4 * beat

    /** The film's rhythm: the score's beat, its first beat at the start. */
    val rhythm: FilmRhythm get() = FilmRhythm(beat, 0.0, true)

    private class Chord(val root: Int, minor: Boolean) {
        val tones = listOf(root, root + if (minor) 3 else 4, root + 7)
    }

    companion object {
        /** The tempo of a mood. */
        fun tempo(mood: Mood): Double = when (mood) {
            Mood.CINEMATIC -> 70.0
            Mood.UPBEAT -> 120.0
            Mood.NOSTALGIC -> 66.0
            Mood.HOME_MOVIE -> 96.0
            Mood.AMBIENT -> 54.0
        }

        /** MIDI note number to frequency (A4 = 440 Hz). */
        fun frequency(pitch: Int): Double = 440 * 2.0.pow((pitch - 69) / 12.0)

        private fun progression(mood: Mood): List<Chord> = when (mood) {
            // I – V – vi – IV in D.
            Mood.CINEMATIC -> listOf(Chord(62, false), Chord(57, false), Chord(59, true), Chord(55, false))

            // I – vi – IV – V in A.
            Mood.UPBEAT -> listOf(Chord(57, false), Chord(54, true), Chord(62, false), Chord(64, false))

            // i – VI – III – VII in A minor.
            Mood.NOSTALGIC -> listOf(Chord(57, true), Chord(53, false), Chord(60, false), Chord(55, false))

            // I – iii – IV – IV in F.
            Mood.HOME_MOVIE -> listOf(Chord(53, false), Chord(57, true), Chord(58, false), Chord(58, false))

            // Imaj – IV in E, two bars each.
            Mood.AMBIENT -> listOf(Chord(52, false), Chord(52, false), Chord(57, false), Chord(57, false))
        }

        /** The score of a mood: 16 bars (8 for the slow ambient one) that end where they begin. */
        @Suppress("LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
        operator fun invoke(mood: Mood): FilmScore {
            val tempo = tempo(mood)
            val bars = if (mood == Mood.AMBIENT) 8 else 16
            val beat = 60 / tempo
            val chords = progression(mood)
            val notes = mutableListOf<Note>()
            fun add(start: Double, length: Double, pitch: Int, velocity: Double, instrument: Instrument) {
                notes += Note(start, length, pitch, velocity, instrument)
            }
            for (bar in 0 until bars) {
                val chord = chords[bar % chords.size]
                val barStart = bar * 4 * beat
                // The second half of the loop is a little fuller than the first.
                val lift = bar >= bars / 2
                when (mood) {
                    Mood.CINEMATIC -> {
                        for (tone in chord.tones) add(barStart, 4 * beat, tone - 12, 0.32, Instrument.PAD)
                        val pattern = listOf(0, 1, 2, 1, 0, 2, 1, 2)
                        for (step in 0 until 8) {
                            val tone = chord.tones[pattern[step]] + if (step == 4 && lift) 12 else 0
                            val velocity = if (step % 2 == 0) 0.55 else 0.4
                            add(barStart + step * beat / 2, beat, tone + 12, velocity, Instrument.PLUCK)
                        }
                        add(barStart, 4 * beat, chord.root - 24, 0.4, Instrument.BASS)
                    }

                    Mood.UPBEAT -> {
                        for (step in 0 until 4) {
                            add(barStart + step * beat, beat / 2, 36, 0.9, Instrument.KICK)
                            val hat = if (step % 2 == 1) 0.55 else 0.4
                            add(barStart + (step + 0.5) * beat, beat / 4, 0, hat, Instrument.HAT)
                            if (lift) add(barStart + (step + 0.25) * beat, beat / 8, 0, 0.18, Instrument.HAT)
                            val bass = chord.root - 24 + if (step == 3) 7 else 0
                            add(barStart + step * beat, beat * 0.9, bass, 0.6, Instrument.BASS)
                        }
                        for ((step, offset) in listOf(0.0, 1.5, 2.5, 3.0).withIndex()) {
                            val velocity = if (step == 0) 0.42 else 0.32
                            for (tone in chord.tones) {
                                add(barStart + offset * beat, beat / 2, tone + 12, velocity, Instrument.PLUCK)
                            }
                        }
                    }

                    Mood.NOSTALGIC -> {
                        for (tone in chord.tones) add(barStart, 4 * beat, tone - 12, 0.26, Instrument.PAD)
                        // A slow melody: chord tones on beats one and three, a passing note on four.
                        val melody = listOf(chord.tones[2] + 12, chord.tones[1] + 12, chord.tones[0] + 14)
                        add(barStart, 2 * beat, melody[0], 0.55, Instrument.PLUCK)
                        add(barStart + 2 * beat, 1.5 * beat, melody[1], 0.45, Instrument.PLUCK)
                        if (lift ||
                            bar % 2 == 1
                        ) {
                            add(barStart + 3.5 * beat, beat / 2, melody[2], 0.35, Instrument.PLUCK)
                        }
                        add(barStart, 4 * beat, chord.root - 24, 0.3, Instrument.BASS)
                    }

                    Mood.HOME_MOVIE -> {
                        for (beatIndex in listOf(0, 2)) {
                            for (tone in chord.tones) {
                                add(barStart + beatIndex * beat, 1.8 * beat, tone, 0.3, Instrument.ORGAN)
                            }
                        }
                        for (step in 0 until 8) {
                            val velocity = if (step % 2 == 0) 0.32 else 0.2
                            add(barStart + step * beat / 2, beat / 4, 0, velocity, Instrument.SHAKER)
                        }
                        add(barStart, beat * 1.5, chord.root - 24, 0.5, Instrument.BASS)
                        add(barStart + 2 * beat, beat * 1.5, chord.root - 17, 0.45, Instrument.BASS)
                        if (lift) add(barStart + 3 * beat, beat, chord.tones[2] + 12, 0.3, Instrument.PLUCK)
                    }

                    Mood.AMBIENT -> {
                        if (bar % 2 == 0) {
                            for (tone in chord.tones + (chord.root + 11)) {
                                add(barStart, 8 * beat, tone - 12, 0.28, Instrument.PAD)
                            }
                            add(barStart, 8 * beat, chord.root - 24, 0.25, Instrument.BASS)
                        }
                        if (lift &&
                            bar % 2 == 1
                        ) {
                            add(barStart + beat, 2 * beat, chord.tones[2] + 12, 0.22, Instrument.PLUCK)
                        }
                    }
                }
            }
            return FilmScore(mood, tempo, bars, notes)
        }
    }
}
