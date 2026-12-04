/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** A place on the zoom ladder: one of the summary levels, or the grid with a column count. */
sealed interface LibraryZoomStop {
    val level: LibraryZoomLevel

    data object Years : LibraryZoomStop {
        override val level = LibraryZoomLevel.YEARS
    }

    data object Months : LibraryZoomStop {
        override val level = LibraryZoomLevel.MONTHS
    }

    data object Days : LibraryZoomStop {
        override val level = LibraryZoomLevel.DAYS
    }

    data class Grid(val columns: Int) : LibraryZoomStop {
        override val level = LibraryZoomLevel.ALL
    }

    companion object {
        fun of(level: LibraryZoomLevel, columns: Int): LibraryZoomStop = when (level) {
            LibraryZoomLevel.YEARS -> Years
            LibraryZoomLevel.MONTHS -> Months
            LibraryZoomLevel.DAYS -> Days
            LibraryZoomLevel.ALL -> Grid(columns)
        }
    }
}

/**
 * The ladder a pinch moves along, most zoomed out first (SPEC §6.4, as iOS §15.5 `LibraryZoomLadder`): years, months,
 * days, then the grid from its densest step (most columns) to its largest tiles. Days sit before the densest grid: they
 * show a few photos of every day, the grid all of them.
 *
 * @param columns the grid's column counts, in any order
 * @param defaultColumns where a pinch in on the days goes when the grid was at its densest step before
 */
class LibraryZoomLadder(columns: IntRange, private val defaultColumns: Int) {
    val stops: List<LibraryZoomStop> =
        listOf(LibraryZoomStop.Years, LibraryZoomStop.Months, LibraryZoomStop.Days) +
            columns.sortedDescending().map { LibraryZoomStop.Grid(it) }

    /** The first grid stop (the densest grid); a pinch out of it goes to the days. */
    val densestGrid: LibraryZoomStop.Grid = stops.filterIsInstance<LibraryZoomStop.Grid>().first()

    /** Where [stop] is; a column count that is not on the ladder counts as the closest one. */
    fun indexOf(stop: LibraryZoomStop): Int {
        val index = stops.indexOf(stop)
        if (index >= 0) return index
        val columns = (stop as? LibraryZoomStop.Grid)?.columns ?: return 0
        return stops.indices.filter { stops[it] is LibraryZoomStop.Grid }
            .minBy { abs((stops[it] as LibraryZoomStop.Grid).columns - columns) }
    }

    /** The stop [steps] rungs further in (positive: larger photos) or out, within the ladder. */
    fun moved(stop: LibraryZoomStop, steps: Int): LibraryZoomStop =
        stops[(indexOf(stop) + steps).coerceIn(0, stops.lastIndex)]

    fun canZoomIn(stop: LibraryZoomStop) = indexOf(stop) < stops.lastIndex

    fun canZoomOut(stop: LibraryZoomStop) = indexOf(stop) > 0

    /**
     * Where a pinch of [steps] from [stop] lands. Zooming in from the cards to the grid goes to the column count the
     * user had before ([previousColumns]), or to the default when that was the densest step (iOS §15.5).
     */
    fun target(stop: LibraryZoomStop, steps: Int, previousColumns: Int): LibraryZoomStop {
        val target = moved(stop, steps)
        if (stop is LibraryZoomStop.Grid || target !is LibraryZoomStop.Grid) return target
        val columns = if (previousColumns == densestGrid.columns) defaultColumns else previousColumns
        return LibraryZoomStop.Grid(columns)
    }
}

/**
 * How a pinch on the cards turns into zoom steps (as iOS §15.5 `LibraryZoomGesture`): the content follows the fingers
 * while they move, and on release it settles on the stop the pinch was heading for, taking its speed into account (a
 * quick pinch goes further, as a fling does).
 */
object LibraryZoomGesture {
    /** Scale factor of a pinch that commits one step; less springs back. */
    const val COMMIT_SCALE = 1.22

    /** Each further factor of this moves one more step (a long or fast pinch). */
    const val STEP_SCALE = 3.0

    /** Seconds of the pinch's speed that are carried on after the release. */
    const val MOMENTUM = 0.12

    /**
     * The most the speed adds, in log scale (a factor of 1.42): enough to commit a short quick pinch, not to skip
     * levels.
     */
    const val MAXIMUM_MOMENTUM = 0.35

    /** The projected scale stays within e^±this. */
    private const val MAXIMUM_LOG_SCALE = 4.0

    /** No pinch moves more than this many steps. */
    const val MAXIMUM_STEPS = 3

    /** The content follows the fingers up to this factor either way. */
    private const val MAXIMUM_SHOWN = 2.5

    /** Beyond the end of the ladder the content moves only this share of the pinch… */
    private const val RESISTANCE = 0.2

    /** …and at most this factor. */
    private const val MAXIMUM_RESISTED = 1.08

    /**
     * What the pinch's speed adds after the release, in log scale (iOS `projectedScale`): its speed relative to its
     * scale, carried on for [MOMENTUM] seconds, at most [MAXIMUM_MOMENTUM] either way. In log space, so that pinching
     * in and out are symmetric.
     *
     * @param scale the pinch's scale now (1: as it began)
     * @param velocity change of the scale per second
     */
    fun carried(scale: Double, velocity: Double): Double {
        if (!scale.isFinite() || scale <= 0) return 0.0
        val speed = if (velocity.isFinite()) velocity else 0.0
        return ((speed / scale) * MOMENTUM).coerceIn(-MAXIMUM_MOMENTUM, MAXIMUM_MOMENTUM)
    }

    /** The scale the pinch would end at if its speed carried on for [MOMENTUM] seconds (iOS `projectedScale`). */
    fun projectedScale(scale: Double, velocity: Double): Double {
        if (!scale.isFinite() || scale <= 0) return 1.0
        val logScale = ln(scale) + carried(scale, velocity)
        return exp(logScale.coerceIn(-MAXIMUM_LOG_SCALE, MAXIMUM_LOG_SCALE))
    }

    /**
     * Steps a pinch that ends at [projectedScale] moves: positive zooms in (larger photos), negative out, 0 springs
     * back.
     */
    fun steps(projectedScale: Double): Int {
        if (!projectedScale.isFinite() || projectedScale <= 0) return 0
        val amount = abs(ln(projectedScale))
        if (amount < ln(COMMIT_SCALE)) return 0
        val steps = 1 + ((amount - ln(COMMIT_SCALE)) / ln(STEP_SCALE)).toInt()
        return (if (projectedScale > 1) 1 else -1) * min(steps, MAXIMUM_STEPS)
    }

    /** The scale shown while the fingers move; past the ends of the ladder the content resists like a rubber band. */
    fun displayScale(scale: Double, canZoomIn: Boolean, canZoomOut: Boolean): Double {
        if (!scale.isFinite() || scale <= 0) return 1.0
        val logScale = ln(scale)
        val resisted = (logScale > 0 && !canZoomIn) || (logScale < 0 && !canZoomOut)
        val limit = if (resisted) ln(MAXIMUM_RESISTED) else ln(MAXIMUM_SHOWN)
        val shown = if (resisted) logScale * RESISTANCE else logScale
        return exp(max(min(shown, limit), -limit))
    }
}

/**
 * The speed of a pinch (UIKit's `UIPinchGestureRecognizer.velocity`): the change of its scale per second over the last
 * [windowMs] before the fingers lifted. Fingers that stood still before lifting have no speed.
 */
class PinchVelocity(private val windowMs: Long = WINDOW_MS) {
    private val times = ArrayDeque<Long>()
    private val scales = ArrayDeque<Double>()

    /** A new pinch begins. */
    fun reset() {
        times.clear()
        scales.clear()
    }

    /** The pinch's scale is [scale] at [timeMs]. */
    fun add(timeMs: Long, scale: Double) {
        if (!scale.isFinite() || scale <= 0) return
        times.addLast(timeMs)
        scales.addLast(scale)
        while (times.size > 2 && times.first() < timeMs - windowMs) {
            times.removeFirst()
            scales.removeFirst()
        }
    }

    /** Scale per second at [nowMs] (the release). */
    fun velocity(nowMs: Long): Double {
        val samples = times.indices.filter { times[it] >= nowMs - windowMs }
        if (samples.size < 2) return 0.0
        val first = samples.first()
        val last = samples.last()
        val seconds = (times[last] - times[first]) / MILLIS_PER_SECOND
        if (seconds <= 0) return 0.0
        return (scales[last] - scales[first]) / seconds
    }

    private companion object {
        /** UIKit looks at about this much of the movement before the release. */
        const val WINDOW_MS = 100L
        const val MILLIS_PER_SECOND = 1000.0
    }
}
