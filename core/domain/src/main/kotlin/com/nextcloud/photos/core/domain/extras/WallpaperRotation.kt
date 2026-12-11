/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.domain.widgets.PhotoRotation
import java.time.LocalDate

/**
 * The wallpaper that changes every day from an album (SPEC §7.22, the counterpart of iOS §16.7.4 Lock Screen album):
 * the album's photos take turns in an order shuffled once per album (as the widgets' rotation), one a day, so every
 * photo comes once before any comes again.
 */
object WallpaperRotation {
    /** At most this many of an album take part (as iOS's Lock Screen album). */
    const val LIMIT = 300

    /** The order is shuffled with a seed of the album, the same on every run. */
    fun seed(albumId: Long): ULong = PhotoRotation.seed("wallpaper:$albumId")

    /**
     * The photo for [day] among [photos] (the album's in its order, at most [LIMIT]); when it is [skip] (cannot be
     * loaded), the next ones are tried, at most [LOOKAHEAD].
     */
    fun <T> pick(photos: List<T>, albumId: Long, day: LocalDate, available: (T) -> Boolean = { true }): T? =
        candidates(photos, albumId, day).firstOrNull(available)

    /** The photo for [day] and the ones tried after it, in order. */
    fun <T> candidates(photos: List<T>, albumId: Long, day: LocalDate): List<T> {
        val shown = photos.take(LIMIT)
        if (shown.isEmpty()) return emptyList()
        val order = PhotoRotation.order(shown.size, seed(albumId))
        val start = PhotoRotation.position(day.toEpochDay(), shown.size)
        return (0 until minOf(shown.size, LOOKAHEAD + 1)).map { shown[order[(start + it) % shown.size]] }
    }

    /** How many photos after the day's one are tried when it cannot be loaded. */
    const val LOOKAHEAD = 5
}
