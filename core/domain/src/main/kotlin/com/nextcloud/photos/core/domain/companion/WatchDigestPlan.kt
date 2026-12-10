/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.companion

import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.WatchDigest
import java.time.LocalDate
import java.time.ZoneId

/** A photo the phone may send to the watch: still images only, nothing archived (the caller filters). */
data class WatchCandidate(
    val fileId: Long,
    val etag: String,
    /** Epoch seconds. */
    val captureTime: Long,
    val offset: Int? = null,
    val place: String? = null,
    val favorite: Boolean = false,
)

/** Which photos the phone sends to the watch for a day (SPEC §10, as iOS §15.3 `WatchDigestPlan`). */
object WatchDigestPlan {
    /** At most this many per section: the watch shows a handful, and every photo costs a transfer over Bluetooth. */
    const val ON_THIS_DAY_LIMIT = 12
    const val FAVORITES_LIMIT = 12

    data class Selection(
        val onThisDay: List<WatchCandidate>,
        val favorites: List<WatchCandidate>,
        val photoOfTheDay: WatchCandidate?,
    )

    /**
     * @param onThisDay today's On this day photos (any order); when empty, [fallbackMemory] fills the section
     * @param fallbackMemory the photos of the newest memory (the year in review or a trip), for days without any
     * @param favorites favourites, newest first
     */
    fun select(
        onThisDay: List<WatchCandidate>,
        fallbackMemory: List<WatchCandidate> = emptyList(),
        favorites: List<WatchCandidate>,
        day: LocalDate,
    ): Selection {
        val source = onThisDay.ifEmpty { fallbackMemory }
        val today = spread(source.sortedWith(NEWEST_FIRST), ON_THIS_DAY_LIMIT)
        val todayIds = today.mapTo(HashSet()) { it.fileId }
        val favs = favorites.filter { it.fileId !in todayIds }.take(FAVORITES_LIMIT)
        return Selection(today, favs, photoOfTheDay(today, favs, day.toEpochDay(), { it.fileId }, { it.favorite }))
    }

    /**
     * One photo a day for the tile and the complication: a favourite of this day in earlier years if there is one,
     * else any of this day's, else a favourite; the same all day, another the next day.
     */
    fun <T> photoOfTheDay(
        today: List<T>,
        favorites: List<T>,
        epochDay: Long,
        id: (T) -> Long,
        isFavorite: (T) -> Boolean,
    ): T? {
        val pool = today.filter(isFavorite).ifEmpty { today }.ifEmpty { favorites }
        if (pool.isEmpty()) return null
        val ordered = pool.sortedBy(id)
        return ordered[Math.floorMod(epochDay, ordered.size.toLong()).toInt()]
    }

    /** Up to [limit] items spread over the whole list (all years of On this day, not only the newest). */
    fun <T> spread(items: List<T>, limit: Int): List<T> {
        if (items.size <= limit || limit <= 0) return items
        val step = items.size.toDouble() / limit
        return (0 until limit).map { items[(it * step).toInt()] }
    }

    /**
     * How many years ago [photo] was taken on [day], counted in calendar years as On this day does, the photo's year
     * where it was taken (else in [zone]).
     */
    fun yearsAgo(photo: WatchDigest.Photo, day: LocalDate, zone: ZoneId): Int =
        day.year - CaptureTime.localDate(photo.captureTime, photo.offset, zone).year

    /**
     * The photo of the day the watch shows on [day]: the phone's choice while the digest is of that day; on a later
     * day before the phone sent a new one, a favourite by the same rule (yesterday's On this day is no longer today's).
     */
    fun photoOfTheDay(digest: WatchDigest, day: LocalDate): WatchDigest.Photo? {
        if (digest.locked || digest.signedOut) return null
        if (digest.day == day.toEpochDay()) return digest.photoOfTheDayEntry
        return photoOfTheDay(
            emptyList(),
            digest.photos(WatchDigest.Section.FAVORITES),
            day.toEpochDay(),
            { it.id },
            { it.favorite },
        )
    }

    private val NEWEST_FIRST = compareByDescending<WatchCandidate> { it.captureTime }.thenByDescending { it.fileId }
}
