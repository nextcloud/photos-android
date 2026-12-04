/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import kotlin.math.hypot

/** A rectangle in pixels, for the morph's geometry without Android types. */
data class MorphRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    /** Big enough to see, with finite coordinates. */
    val isVisible: Boolean
        get() = left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            width > MINIMUM_SIZE && height > MINIMUM_SIZE

    fun intersects(other: MorphRect): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    companion object {
        private const val MINIMUM_SIZE = 0.5f

        /** The rectangle [fraction] of the way from [start] to [stop]. */
        fun lerp(start: MorphRect, stop: MorphRect, fraction: Float) = MorphRect(
            start.left + (stop.left - start.left) * fraction,
            start.top + (stop.top - start.top) * fraction,
            start.right + (stop.right - start.right) * fraction,
            start.bottom + (stop.bottom - start.bottom) * fraction,
        )
    }
}

/**
 * One photo moving from its place on the old level ([from]) to its place on the new one ([to]).
 *
 * @param source the photo shown at the start
 * @param destination the photo shown at the end; another one only for the hero (the card under the fingers, whose own
 *   photo is not on the new level): the picture cross-fades while it moves
 */
data class ZoomFlight(val source: Long, val destination: Long, val from: MorphRect, val to: MorphRect) {
    val crossFades: Boolean get() = source != destination

    /** Where the photo is at [fraction] of its way. */
    fun frame(fraction: Float): MorphRect = MorphRect.lerp(from, to, fraction)
}

/** What a level change looks like. */
enum class ZoomMorphStyle {
    /** The shared photos travel; the rest cross-fades with a slight scale. */
    FLIGHTS,

    /** A plain cross-fade (animations off: no movement, no zoom). */
    CROSS_FADE,
}

/**
 * How the Library's zoom levels morph into each other (SPEC §6.4, as iOS §17.5 `LibraryZoomMorph`): the photos seen on
 * both levels travel and scale from where they were to where they are on the new level, instead of the levels only
 * cross-fading. A year's key photo is also the key photo of the month and day it was taken in ([KeyPhoto] picks the
 * first best photo of a range), and a day's highlights are tiles of the grid, so the same photo is found on both sides
 * by its id.
 */
object LibraryZoomMorph {
    /** No more photos than this travel at once; the rest cross-fade with their level. */
    const val MAXIMUM_FLIGHTS = 24

    /** The levels cross-fade in this time… */
    const val LEVEL_MS = 380L

    /** …while the photos travel in this time. */
    const val FLIGHT_MS = 440L

    /** A plain cross-fade with animations off (iOS: Reduce Motion). */
    const val CROSS_FADE_MS = 200L

    /** The levels grow or shrink by this much while they cross-fade (0.94 / 1.06), around the fingers. */
    const val LEVEL_SCALE = 0.06f

    private const val YEAR_CORNER_DP = 14f
    private const val MONTH_CORNER_DP = 10f

    fun style(reducedMotion: Boolean): ZoomMorphStyle =
        if (reducedMotion) ZoomMorphStyle.CROSS_FADE else ZoomMorphStyle.FLIGHTS

    /** How long a level change of [style] takes. */
    fun durationMs(style: ZoomMorphStyle): Long = when (style) {
        ZoomMorphStyle.FLIGHTS -> maxOf(LEVEL_MS, FLIGHT_MS)
        ZoomMorphStyle.CROSS_FADE -> CROSS_FADE_MS
    }

    /** How far the levels' cross-fade is (0…1, linear) [elapsedMs] into a change of [style]. */
    fun levelFraction(elapsedMs: Float, style: ZoomMorphStyle): Float = fraction(
        elapsedMs,
        if (style == ZoomMorphStyle.FLIGHTS) LEVEL_MS else CROSS_FADE_MS,
    )

    /** How far the photos are on their way (0…1, linear) [elapsedMs] into a change. */
    fun flightFraction(elapsedMs: Float): Float = fraction(elapsedMs, FLIGHT_MS)

    /**
     * The scale of a level at [fraction] of the cross-fade: the level that is left grows (zooming in) or shrinks
     * (zooming out) away from 1, the new one arrives at 1 from the other side, as if the camera moved through them.
     */
    fun levelScale(fraction: Float, zoomedIn: Boolean, incoming: Boolean): Float {
        val towards = if (zoomedIn) LEVEL_SCALE else -LEVEL_SCALE
        val f = fraction.coerceIn(0f, 1f)
        return if (incoming) 1f - towards * (1f - f) else 1f + towards * f
    }

    /** The corner radius in dp a photo has on each level: cards are rounded, the days' mosaic and the grid square. */
    fun cornerRadiusDp(level: LibraryZoomLevel): Float = when (level) {
        LibraryZoomLevel.YEARS -> YEAR_CORNER_DP
        LibraryZoomLevel.MONTHS -> MONTH_CORNER_DP
        LibraryZoomLevel.DAYS, LibraryZoomLevel.ALL -> 0f
    }

    /**
     * The flights of a level change: the photos on screen on both levels, the closest to the fingers first.
     *
     * @param source frames of the photos on screen on the old level (as the user sees them: a pinch's scale included)
     * @param destination frames of the photos on screen on the new level
     * @param hero the photo of the card the zoom started from and the photo of the card it arrives at; it travels even
     *   when the two differ (a month whose key photo is not the year's)
     * @param viewport the visible area; photos outside it on either side do not travel
     * @param anchorX where the zoom started (the fingers); the photos closest to it are kept when there are too many
     */
    fun flights(
        source: Map<Long, MorphRect>,
        destination: Map<Long, MorphRect>,
        hero: Pair<Long, Long>?,
        viewport: MorphRect,
        anchorX: Float,
        anchorY: Float,
        limit: Int = MAXIMUM_FLIGHTS,
    ): List<ZoomFlight> {
        if (limit <= 0) return emptyList()
        val visible = { rect: MorphRect -> rect.isVisible && rect.intersects(viewport) }
        val flights = source.mapNotNull { (id, from) ->
            val to = destination[id]
            if (visible(from) && to != null && visible(to)) ZoomFlight(id, id, from, to) else null
        }.sortedBy { hypot(it.from.centerX - anchorX, it.from.centerY - anchorY) }.take(limit).toMutableList()
        val heroFlight = hero?.takeIf { it.first != it.second }?.let { (first, second) ->
            val from = source[first]?.takeIf(visible)
            val to = destination[second]?.takeIf(visible)
            if (from != null && to != null) ZoomFlight(first, second, from, to) else null
        }
        // The hero travels even when its own photo is not on the new level, unless its photo or its target travel
        // already.
        val taken = heroFlight != null &&
            flights.any { it.source == heroFlight.source || it.destination == heroFlight.destination }
        if (heroFlight != null && !taken) {
            if (flights.size == limit) flights.removeAt(flights.lastIndex)
            flights.add(0, heroFlight)
        }
        return flights
    }

    private fun fraction(elapsedMs: Float, durationMs: Long): Float =
        if (durationMs <= 0) 1f else (elapsedMs / durationMs).coerceIn(0f, 1f)
}
