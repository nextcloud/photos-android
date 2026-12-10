/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
@file:Suppress("MagicNumber")

package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.model.FilmStyle

// The numbers of each style are photos-apple's `FilmStyle` (iOS §16.6), so a film looks the same on both.

/** About how long a picture stays on screen (seconds); the beat decides the exact length. */
val FilmStyle.shotSeconds: Double
    get() = when (this) {
        FilmStyle.CINEMATIC -> 3.4
        FilmStyle.UPBEAT -> 1.8
        FilmStyle.BLACK_AND_WHITE -> 3.8
        FilmStyle.SUPER_EIGHT -> 2.6
        FilmStyle.CALM -> 5.2
    }

/** A favourite stays this many times as long (never longer than [longestFavourite]). */
val FilmStyle.favouriteFactor: Int get() = if (this == FilmStyle.CALM) 1 else 2

/** Favourites are never held longer than this (seconds). */
val FilmStyle.longestFavourite: Double
    get() = when (this) {
        FilmStyle.UPBEAT -> 4.0
        FilmStyle.CALM -> 6.0
        else -> 7.0
    }

/** The cross-fade of the steady rhythm (no music, or no clear beat), seconds. */
val FilmStyle.steadyCrossfade: Double
    get() = when (this) {
        FilmStyle.CINEMATIC -> 0.8
        FilmStyle.UPBEAT -> 0.3
        FilmStyle.BLACK_AND_WHITE -> 1.1
        FilmStyle.SUPER_EIGHT -> 0.45
        FilmStyle.CALM -> 1.8
    }

/** With music: within a day or stop the pictures cut on the beat; false: every picture dissolves in. */
val FilmStyle.cutsWithinChapter: Boolean get() = this != FilmStyle.CALM

/** With music: how many beats the dissolve into a new day (or every picture in Calm) lasts. */
val FilmStyle.musicalDissolveBeats: Double
    get() = when (this) {
        FilmStyle.CINEMATIC, FilmStyle.BLACK_AND_WHITE -> 1.0
        FilmStyle.UPBEAT, FilmStyle.SUPER_EIGHT -> 0.5
        FilmStyle.CALM -> 2.0
    }

/** How far the camera moves in (1: not at all). */
val FilmStyle.zoom: Double
    get() = when (this) {
        FilmStyle.CINEMATIC -> 1.15
        FilmStyle.UPBEAT -> 1.22
        FilmStyle.BLACK_AND_WHITE -> 1.12
        FilmStyle.SUPER_EIGHT -> 1.1
        FilmStyle.CALM -> 1.08
    }

/** The steady rhythm of this style: four beats a picture. */
val FilmStyle.steadyRhythm: FilmRhythm
    get() = if (this == FilmStyle.CINEMATIC) FilmRhythm.STEADY else FilmRhythm(shotSeconds / 4, 0.0, false)

/** The picture's look. */
val FilmStyle.look: FilmLook
    get() = when (this) {
        FilmStyle.CINEMATIC -> FilmLook.NONE

        FilmStyle.UPBEAT -> FilmLook(saturation = 1.18, contrast = 1.07, brightness = 0.01, warmth = 0.03)

        FilmStyle.BLACK_AND_WHITE ->
            FilmLook(saturation = 0.0, contrast = 1.2, brightness = -0.01, fade = 0.035, vignette = 0.35, grain = 0.14)

        FilmStyle.SUPER_EIGHT -> FilmLook(
            saturation = 0.82,
            contrast = 1.06,
            brightness = 0.02,
            warmth = 0.14,
            fade = 0.09,
            vignette = 0.6,
            grain = 0.38,
            jitter = 0.0035,
            flicker = 0.05,
        )

        FilmStyle.CALM ->
            FilmLook(saturation = 0.9, contrast = 0.95, brightness = 0.015, warmth = 0.05, fade = 0.04, vignette = 0.18)
    }

/** The mood of the style's own score. */
val FilmStyle.score: FilmScore.Mood
    get() = when (this) {
        FilmStyle.CINEMATIC -> FilmScore.Mood.CINEMATIC
        FilmStyle.UPBEAT -> FilmScore.Mood.UPBEAT
        FilmStyle.BLACK_AND_WHITE -> FilmScore.Mood.NOSTALGIC
        FilmStyle.SUPER_EIGHT -> FilmScore.Mood.HOME_MOVIE
        FilmStyle.CALM -> FilmScore.Mood.AMBIENT
    }

/**
 * A picture look of a film style (as photos-apple `FilmLook`), applied the same way by the player and the video
 * export: colour (saturation, contrast, brightness, warmth, faded blacks), a vignette, and for the home movie grain, a
 * jittering gate and flickering light that change with every film frame (18 a second, as Super 8 ran).
 */
data class FilmLook(
    /** 1 unchanged, 0 monochrome. */
    val saturation: Double = 1.0,
    /** 1 unchanged. */
    val contrast: Double = 1.0,
    /** Added to every channel (−1…1). */
    val brightness: Double = 0.0,
    /** Towards amber (positive) or blue (negative). */
    val warmth: Double = 0.0,
    /** Lifts the blacks: 0 none, 0.1 a faded print. */
    val fade: Double = 0.0,
    /** How dark the corners get (0…1). */
    val vignette: Double = 0.0,
    /** How strong the grain is (0…1). */
    val grain: Double = 0.0,
    /** How far the frame jumps, as a share of the frame's height. */
    val jitter: Double = 0.0,
    /** How much the light varies from frame to frame (0…1). */
    val flicker: Double = 0.0,
) {
    /** The pictures' colours are changed. */
    val gradesColour: Boolean
        get() = saturation != 1.0 || contrast != 1.0 || brightness != 0.0 || warmth != 0.0 || fade != 0.0

    /** Changes from frame to frame (grain, jitter, flicker). */
    val isAnimated: Boolean get() = grain > 0 || jitter > 0 || flicker > 0

    /** How far the gate is off at [time], as a share of the frame's height (x, y); now and then a jump. */
    fun jitterOffset(time: Double): Pair<Double, Double> {
        if (jitter <= 0) return 0.0 to 0.0
        val frame = frame(time).toLong()
        val a = noise(frame * 2 + 1)
        val b = noise(frame * 2 + 2)
        val jump = if (noise(frame * 7 + 3) > 0.9) 2.5 else 1.0
        return (a - 0.5) * jitter * 0.6 to (b - 0.5) * jitter * 2 * jump
    }

    /** How bright the frame is at [time] (1: unchanged). */
    fun light(time: Double): Double = if (flicker <= 0) 1.0 else 1 - flicker * noise(frame(time).toLong() * 3 + 11)

    /** Where the grain pattern is placed at [time] (0…1 across and down): it changes with each film frame. */
    fun grainOffset(time: Double): Pair<Double, Double> {
        val frame = frame(time).toLong()
        return noise(frame * 5 + 17) to noise(frame * 5 + 19)
    }

    /** The frame is drawn this much larger, so the jittering gate never shows an edge. */
    val overscan: Double get() = 1 + jitter * 6

    /** How dark the vignette's corners get. */
    val vignetteOpacity: Double get() = minOf(1.0, vignette * 0.85)

    /** How far the grain's noise is pulled away from mid grey. */
    val grainStrength: Double get() = minOf(1.0, grain * 0.55)

    /** The vignette's clear middle and darkest edge from the frame's centre, in pixels. */
    fun vignetteRadii(width: Double, height: Double): Pair<Double, Double> {
        val half = kotlin.math.hypot(width, height) / 2
        return half * 0.45 to half * 1.05
    }

    /**
     * The colour change as a 3 × 4 matrix (rows r, g, b; columns r, g, b, bias on 0…1 values), so every renderer
     * applies the same numbers: saturation around the Rec. 709 luma, contrast around mid grey, brightness, warmth,
     * then faded blacks.
     */
    val colourMatrix: List<DoubleArray>
        get() {
            val lr = 0.2126
            val lg = 0.7152
            val lb = 0.0722
            val s = saturation
            val m = listOf(
                doubleArrayOf(lr * (1 - s) + s, lg * (1 - s), lb * (1 - s), 0.0),
                doubleArrayOf(lr * (1 - s), lg * (1 - s) + s, lb * (1 - s), 0.0),
                doubleArrayOf(lr * (1 - s), lg * (1 - s), lb * (1 - s) + s, 0.0),
            )
            for (row in m) {
                for (column in 0..2) row[column] *= contrast
                row[3] = row[3] * contrast + 0.5 * (1 - contrast) + brightness
            }
            val gains = doubleArrayOf(1 + warmth * 0.55, 1 + warmth * 0.12, 1 - warmth * 0.6)
            for ((index, row) in m.withIndex()) for (column in 0..3) row[column] *= gains[index]
            for (row in m) {
                for (column in 0..3) row[column] *= 1 - fade
                row[3] += fade
            }
            return m
        }

    /** [colourMatrix] applied to one colour (0…1), clamped; for tests and anything drawn by hand. */
    fun graded(r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val m = colourMatrix
        fun channel(row: Int) = (m[row][0] * r + m[row][1] * g + m[row][2] * b + m[row][3]).coerceIn(0.0, 1.0)
        return Triple(channel(0), channel(1), channel(2))
    }

    companion object {
        val NONE = FilmLook()

        /** The home movie's frame rate: grain, gate and light change this often. */
        const val FILM_FRAME_RATE = 18.0

        /** The film frame at [time]. */
        fun frame(time: Double): Int = kotlin.math.floor(maxOf(0.0, time) * FILM_FRAME_RATE).toInt()

        /** How big a grain is in a frame of this height (pixels): the same share of the frame as in the video. */
        fun grainSize(frameHeight: Double): Double = maxOf(0.5, frameHeight / 540)

        /** A deterministic value in 0 until 1 for [seed] (SplitMix64): the player and the video look the same. */
        fun noise(seed: Long): Double {
            var z = seed + -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 11).toDouble() / (1L shl 53).toDouble()
        }
    }
}
