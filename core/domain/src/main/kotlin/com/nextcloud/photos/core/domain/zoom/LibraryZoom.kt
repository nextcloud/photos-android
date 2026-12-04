/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import kotlin.math.abs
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
 * while they move, and on release it settles on the stop the pinch was heading for.
 */
object LibraryZoomGesture {
    /** Scale factor of a pinch that commits one step; less springs back. */
    const val COMMIT_SCALE = 1.22

    /** Each further factor of this moves one more step (a long pinch). */
    const val STEP_SCALE = 3.0

    /** No pinch moves more than this many steps. */
    const val MAXIMUM_STEPS = 3

    /** The content follows the fingers up to this factor either way. */
    private const val MAXIMUM_SHOWN = 2.5

    /** Beyond the end of the ladder the content moves only this share of the pinch… */
    private const val RESISTANCE = 0.2

    /** …and at most this factor. */
    private const val MAXIMUM_RESISTED = 1.08

    /** Steps a pinch that ends at [scale] moves: positive zooms in (larger photos), negative out, 0 springs back. */
    fun steps(scale: Double): Int {
        if (!scale.isFinite() || scale <= 0) return 0
        val amount = abs(ln(scale))
        if (amount < ln(COMMIT_SCALE)) return 0
        val steps = 1 + ((amount - ln(COMMIT_SCALE)) / ln(STEP_SCALE)).toInt()
        return (if (scale > 1) 1 else -1) * min(steps, MAXIMUM_STEPS)
    }

    /** The scale shown while the fingers move; past the ends of the ladder the content resists like a rubber band. */
    fun displayScale(scale: Double, canZoomIn: Boolean, canZoomOut: Boolean): Double {
        if (!scale.isFinite() || scale <= 0) return 1.0
        val logScale = ln(scale)
        val resisted = (logScale > 0 && !canZoomIn) || (logScale < 0 && !canZoomOut)
        val limit = if (resisted) ln(MAXIMUM_RESISTED) else ln(MAXIMUM_SHOWN)
        val shown = if (resisted) logScale * RESISTANCE else logScale
        return kotlin.math.exp(max(min(shown, limit), -limit))
    }
}
