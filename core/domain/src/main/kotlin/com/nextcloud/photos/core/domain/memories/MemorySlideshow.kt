/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

/**
 * Timing and stepping of a memory's slideshow (ME-4, as photos-apple `Slideshow`), free of UI types so it can be
 * tested. The slideshow starts with a title card (slide 0) and then shows the memory's photos; it starts over after
 * the last one.
 */
object MemorySlideshow {
    /** How long a photo (and the title card) is shown. */
    const val INTERVAL_MS = 4_000L

    /** How long the music fades in when the slideshow starts. */
    const val MUSIC_FADE_IN_MS = 2_000L

    /** The controls hide after this long while the slideshow plays. */
    const val CONTROLS_HIDE_MS = 3_500L

    private const val CROSSFADE_MS = 1_200
    private const val REDUCED_CROSSFADE_MS = 400
    private const val DRIFT_SCALE = 1.08f
    private const val DRIFT_EXTRA_MS = 1_500L

    /** The cross-fade between two slides; shorter with reduced motion (a dissolve, no movement). */
    fun crossfadeMs(reducedMotion: Boolean): Int = if (reducedMotion) REDUCED_CROSSFADE_MS else CROSSFADE_MS

    /** How much a photo slowly grows while it is shown (Ken Burns); not at all with reduced motion. */
    fun driftScale(reducedMotion: Boolean): Float = if (reducedMotion) 1f else DRIFT_SCALE

    /** The slow zoom lasts a little longer than the photo is shown, so it never stops before the cross-fade. */
    const val DRIFT_MS: Long = INTERVAL_MS + DRIFT_EXTRA_MS

    /** Slides: the title card and then [photoCount] photos. */
    fun slideCount(photoCount: Int): Int = photoCount + 1

    /** The slide after [index]: the slideshow starts over after the last one. */
    fun next(index: Int, count: Int): Int = if (count <= 0) 0 else (index + 1) % count

    /** The slide before [index]: the last one before the first. */
    fun previous(index: Int, count: Int): Int = if (count <= 0) 0 else (index - 1 + count) % count

    /**
     * Whether the slideshow plays by itself when it opens. Not with TalkBack: slides that change on their own would
     * pull the description away while it is read; the user steps through them instead.
     */
    fun startsPlaying(screenReader: Boolean): Boolean = !screenReader

    /** The music's volume [elapsedMs] after it started: it fades in over [MUSIC_FADE_IN_MS]. */
    fun musicVolume(elapsedMs: Long): Float = (elapsedMs.toFloat() / MUSIC_FADE_IN_MS).coerceIn(0f, 1f)
}
