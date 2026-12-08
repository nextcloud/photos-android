/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.widgets

import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.WidgetInterval
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Which photo a widget shows (SPEC §7.22, as iOS `AmbientPhotos`): only still images (no videos, no video halves of
 * Live Photos, which the timeline never lists), nothing archived (§7.13), at most [LIMIT] of a source.
 */
object WidgetPhotos {
    /** At most this many photos take part in a rotation; enough for weeks of changing pictures. */
    const val LIMIT = 500

    /**
     * How many photos after the slot's one are tried when its preview is not on the device: widgets only read the
     * preview cache (no network), so a photo never seen in the app is passed over.
     */
    const val LOOKAHEAD = 24

    /** A photo may be shown in a widget. */
    fun isEligible(entry: TimelineEntry): Boolean =
        entry.kind == MediaKind.IMAGE && !ArchivePaths.isArchived(entry.path)

    /** The photos of a source in its order, eligible ones only, at most [LIMIT]. */
    fun eligible(entries: List<TimelineEntry>): List<TimelineEntry> = entries.asSequence()
        .filter(::isEligible)
        .take(LIMIT)
        .toList()

    /**
     * The photos for the Memories source (as iOS): On this day when today has any, nearest year first; otherwise the
     * year in review, then the newest trip.
     */
    fun memoryPhotos(snapshot: MemoriesSnapshot): List<Long> {
        if (snapshot.onThisDay.isNotEmpty()) return snapshot.onThisDay.flatMap(Memory::items)
        return (snapshot.recap ?: snapshot.trips.firstOrNull())?.items.orEmpty()
    }

    /**
     * The photo of the time slot [nowMillis] is in, among [photos] in the source's order: shuffled with [seed]
     * (null keeps the order). When the slot's photo is not [available] (no preview on the device), the next ones of
     * the order are tried, up to [LOOKAHEAD].
     */
    fun <T> pick(
        photos: List<T>,
        nowMillis: Long,
        intervalMillis: Long,
        seed: ULong?,
        available: (T) -> Boolean = { true },
    ): T? {
        if (photos.isEmpty()) return null
        val order = PhotoRotation.order(photos.size, seed)
        val start = PhotoRotation.position(PhotoRotation.slot(nowMillis, intervalMillis), photos.size)
        for (step in 0 until min(photos.size, LOOKAHEAD + 1)) {
            val photo = photos[order[(start + step) % photos.size]]
            if (available(photo)) return photo
        }
        return null
    }
}

/** When the widgets are drawn anew (SPEC §7.22): WorkManager's periodic work, within its limits. */
object WidgetRefresh {
    /** WorkManager runs periodic work at most every 15 minutes. */
    const val MINIMUM_MILLIS = 15 * 60_000L

    /** The photo widgets other than the frame change every hour (as iOS's On this day and Favourites widgets). */
    val DEFAULT = WidgetInterval.HOUR

    /**
     * The period of the refresh work for the photo widgets on the home screen with [intervals]: the shortest one,
     * at least [MINIMUM_MILLIS] and at most an hour, so On this day follows the day. Null when there is none.
     */
    fun periodMillis(intervals: Collection<WidgetInterval>): Long? = intervals.minOfOrNull { it.millis }
        ?.coerceIn(MINIMUM_MILLIS, DEFAULT.millis)
}

/**
 * How large a widget's photo is decoded (SPEC §7.22, as iOS: the widget's pixel size, at most [MAX_EDGE]). The system
 * refuses a widget whose bitmaps take more than 1.5 × the screen's size × 4 bytes, so a photo also stays well within
 * that (a quarter of it, as the launcher may hold the layouts for two sizes and the widget is drawn again on updates).
 */
object WidgetBitmaps {
    const val MAX_EDGE = 1200
    const val MIN_EDGE = 64
    private const val BYTES_PER_PIXEL = 4
    private const val SYSTEM_FACTOR = 1.5
    private const val SHARE = 4

    /** The longest edge in pixels a photo for a widget of [widthPx] × [heightPx] is decoded to. */
    fun maxEdge(widthPx: Int, heightPx: Int, screenWidthPx: Int, screenHeightPx: Int): Int {
        val wanted = min(max(widthPx, heightPx), MAX_EDGE)
        val budgetPixels = screenWidthPx.toDouble() * screenHeightPx * BYTES_PER_PIXEL * SYSTEM_FACTOR /
            BYTES_PER_PIXEL / SHARE
        // A square photo is the worst case for an edge.
        val allowed = sqrt(budgetPixels).toInt()
        return min(wanted, allowed).coerceAtLeast(MIN_EDGE)
    }

    /** The power of two the decoder may shrink a [width] × [height] image by and still cover [maxEdge]. */
    fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }
}
