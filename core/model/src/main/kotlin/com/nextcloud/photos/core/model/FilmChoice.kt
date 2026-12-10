/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * How a memory film is told (SPEC §8, as iOS §16.6 `FilmStyle`): pacing, transitions, camera, look and the mood of its
 * music. The serial names are iOS's raw values, so a choice reads the same on both.
 */
@Serializable
enum class FilmStyle {
    /** Calm Ken Burns moves, cuts on the beat within a day, dissolves between days (the default). */
    @SerialName("cinematic")
    CINEMATIC,

    /** Quick cuts on every beat, a livelier camera, punchier colours. */
    @SerialName("upbeat")
    UPBEAT,

    /** Monochrome with deep contrast, slow dissolves, a little grain. */
    @SerialName("blackAndWhite")
    BLACK_AND_WHITE,

    /** A home movie: warm faded colours, grain, a gate that jitters and light that flickers. */
    @SerialName("superEight")
    SUPER_EIGHT,

    /** Long dissolves, slow drifting camera, soft colours. */
    @SerialName("calm")
    CALM,

    ;

    companion object {
        val STANDARD = CINEMATIC
    }
}

/** The music of a memory film (as iOS `FilmSoundtrack`). */
@Serializable
enum class FilmSoundtrack {
    /** The style's own score, made on the device. */
    @SerialName("style")
    STYLE,

    /** The music the user chose for memories (Settings › memory music): the style changes only the pacing. */
    @SerialName("mine")
    MINE,

    /** Silence (videos keep their own sound). */
    @SerialName("none")
    NONE,
}

/** A memory's style and music, remembered per memory on this device (as iOS `FilmChoice`). */
@Serializable
data class FilmChoice(val style: FilmStyle = FilmStyle.STANDARD, val soundtrack: FilmSoundtrack) {
    companion object {
        /** Without a choice: the user's music when they chose one, else the style's score (as iOS). */
        fun standard(hasOwnMusic: Boolean): FilmChoice =
            FilmChoice(FilmStyle.STANDARD, if (hasOwnMusic) FilmSoundtrack.MINE else FilmSoundtrack.STYLE)
    }
}
