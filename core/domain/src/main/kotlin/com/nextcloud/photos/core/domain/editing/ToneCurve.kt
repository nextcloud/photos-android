/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/** One point of a tone curve: input and output level, both 0…1 in sRGB (gamma-encoded) values. */
data class CurvePoint(val x: Double, val y: Double)

/**
 * A tone curve (docs/EDIT-FORMAT.md §4.4, as iOS `ToneCurve`): points joined by a monotone cubic spline
 * (Fritsch–Carlson), flat left of the first and right of the last point.
 */
class ToneCurve private constructor(
    /** Sorted by x, at least two; the ends need not be at 0 and 1 (moving them sets the black and white points). */
    val points: List<CurvePoint>,
) {
    /** Every point lies on the diagonal from (0, 0) to (1, 1): the curve changes nothing. */
    val isIdentity: Boolean
        get() = points.first().x == 0.0 && points.last().x == 1.0 && points.all { abs(it.x - it.y) < IDENTITY_SLACK }

    /** The curve with [point] added (or the point at that place moved). */
    fun adding(point: CurvePoint): ToneCurve = of(points + point)

    /** The curve without the point at [index]; the two ends stay. */
    fun removing(index: Int): ToneCurve {
        if (index <= 0 || index >= points.lastIndex) return this
        return of(points.filterIndexed { i, _ -> i != index })
    }

    /** The point at [index] moved to [point], kept between its neighbours (as iOS `moving(at:to:)`). */
    fun moving(index: Int, point: CurvePoint): ToneCurve {
        if (index !in points.indices) return this
        val lower = if (index > 0) points[index - 1].x + MINIMUM_GAP else 0.0
        val upper = if (index < points.lastIndex) points[index + 1].x - MINIMUM_GAP else 1.0
        val x = if (index == 0 &&
            points.size > 1
        ) {
            minOf(point.x, upper)
        } else {
            point.x.coerceIn(lower, maxOf(lower, upper))
        }
        val next = points.toMutableList()
        next[index] = CurvePoint(x.coerceIn(0.0, 1.0), point.y.coerceIn(0.0, 1.0))
        return of(next)
    }

    /** Tangents of the monotone cubic Hermite spline at each point (EDIT-FORMAT §4.4 steps 1–3). */
    private val tangents: DoubleArray by lazy {
        val count = points.size
        val slopes = DoubleArray(count - 1) { k ->
            val dx = points[k + 1].x - points[k].x
            if (dx > 0) (points[k + 1].y - points[k].y) / dx else 0.0
        }
        val m = DoubleArray(count)
        m[0] = slopes[0]
        m[count - 1] = slopes[count - 2]
        for (k in 1 until count - 1) {
            m[k] = if (slopes[k - 1] * slopes[k] <= 0) 0.0 else (slopes[k - 1] + slopes[k]) / 2
        }
        for (k in 0 until count - 1) {
            if (slopes[k] == 0.0) {
                m[k] = 0.0
                m[k + 1] = 0.0
                continue
            }
            val alpha = m[k] / slopes[k]
            val beta = m[k + 1] / slopes[k]
            val length = alpha * alpha + beta * beta
            if (length > MAX_TANGENT_LENGTH) {
                val tau = TANGENT_LIMIT / sqrt(length)
                m[k] = tau * alpha * slopes[k]
                m[k + 1] = tau * beta * slopes[k]
            }
        }
        m
    }

    /** The output level for input [x] (0…1), clamped to 0…1. */
    @Suppress("MagicNumber") // the cubic Hermite basis of EDIT-FORMAT §4.4
    fun value(x: Double): Double {
        val first = points.first()
        val last = points.last()
        val result = when {
            x <= first.x -> first.y

            x >= last.x -> last.y

            else -> {
                var k = 0
                while (k < points.size - 2 && x > points[k + 1].x) k++
                val p0 = points[k]
                val p1 = points[k + 1]
                val h = p1.x - p0.x
                val t = if (h > 0) (x - p0.x) / h else 0.0
                val t2 = t * t
                val t3 = t2 * t
                (2 * t3 - 3 * t2 + 1) * p0.y + (t3 - 2 * t2 + t) * h * tangents[k] +
                    (-2 * t3 + 3 * t2) * p1.y + (t3 - t2) * h * tangents[k + 1]
            }
        }
        return result.coerceIn(0.0, 1.0)
    }

    /** The curve sampled at [count] evenly spaced inputs from 0 to 1. */
    fun table(count: Int): DoubleArray = DoubleArray(count) {
        value(
            if (count >
                1
            ) {
                it.toDouble() / (count - 1)
            } else {
                0.0
            },
        )
    }

    override fun equals(other: Any?): Boolean = other is ToneCurve && other.points == points

    override fun hashCode(): Int = points.hashCode()

    override fun toString(): String = "ToneCurve($points)"

    companion object {
        /** Most points a curve keeps. */
        const val MAXIMUM_POINTS = 16

        /** Two points closer than this in x are one point. */
        const val MINIMUM_GAP = 0.01
        private const val IDENTITY_SLACK = 0.0005
        private const val MAX_TANGENT_LENGTH = 9.0
        private const val TANGENT_LIMIT = 3.0

        /** The straight line. */
        val IDENTITY = ToneCurve(listOf(CurvePoint(0.0, 0.0), CurvePoint(1.0, 1.0)))

        /**
         * A curve through [points] as every reader cleans them (EDIT-FORMAT §4.4): clamped to 0…1, non-finite points
         * dropped, sorted, points closer than [MINIMUM_GAP] merged (the later one wins), at most [MAXIMUM_POINTS] (the
         * first 15 and the last); fewer than two points are the straight line.
         */
        fun of(points: List<CurvePoint>): ToneCurve {
            val clean = points.filter { it.x.isFinite() && it.y.isFinite() }
                .map { CurvePoint(it.x.coerceIn(0.0, 1.0), it.y.coerceIn(0.0, 1.0)) }
                .sortedBy { it.x }
            val merged = mutableListOf<CurvePoint>()
            for (point in clean) {
                if (merged.isNotEmpty() && point.x - merged.last().x < MINIMUM_GAP) {
                    merged[merged.lastIndex] = point
                } else {
                    merged += point
                }
            }
            val kept = if (merged.size > MAXIMUM_POINTS) merged.take(MAXIMUM_POINTS - 1) + merged.last() else merged
            return if (kept.size >= 2) ToneCurve(kept) else IDENTITY
        }

        /** Shorthand for `of(listOf(CurvePoint(x0, y0), …))` with pairs. */
        fun of(vararg points: Pair<Double, Double>): ToneCurve = of(points.map { CurvePoint(it.first, it.second) })
    }
}

/** The curve of all three channels and one per channel (EDIT-FORMAT §4.4); the recipe's keys are the names. */
enum class CurveChannel(val key: String) {
    RGB("rgb"),
    RED("red"),
    GREEN("green"),
    BLUE("blue"),
}

/** The curves of a photo: RGB first, then each channel's (`red_out = red(rgb(red_in))`). */
data class ToneCurves(
    val rgb: ToneCurve = ToneCurve.IDENTITY,
    val red: ToneCurve = ToneCurve.IDENTITY,
    val green: ToneCurve = ToneCurve.IDENTITY,
    val blue: ToneCurve = ToneCurve.IDENTITY,
) {
    operator fun get(channel: CurveChannel): ToneCurve = when (channel) {
        CurveChannel.RGB -> rgb
        CurveChannel.RED -> red
        CurveChannel.GREEN -> green
        CurveChannel.BLUE -> blue
    }

    fun with(channel: CurveChannel, curve: ToneCurve): ToneCurves = when (channel) {
        CurveChannel.RGB -> copy(rgb = curve)
        CurveChannel.RED -> copy(red = curve)
        CurveChannel.GREEN -> copy(green = curve)
        CurveChannel.BLUE -> copy(blue = curve)
    }

    val isIdentity: Boolean get() = CurveChannel.entries.all { get(it).isIdentity }

    /**
     * The lookup table a renderer applies (as iOS `ToneCurves.table()`): for [size] input levels the red, green and
     * blue outputs, interleaved; each channel's curve is read between its two nearest entries.
     */
    fun table(size: Int = TABLE_SIZE): FloatArray {
        val master = rgb.table(size)
        val channels = listOf(red, green, blue).map { if (it.isIdentity) null else it.table(size) }
        val data = FloatArray(size * CHANNELS)
        for (index in 0 until size) {
            val level = master[index]
            channels.forEachIndexed { channel, table ->
                data[index * CHANNELS + channel] =
                    if (table == null) level.toFloat() else sample(table, level).toFloat()
            }
        }
        return data
    }

    companion object {
        /** Entries of the renderer's table (as iOS). */
        const val TABLE_SIZE = 1024
        const val CHANNELS = 3

        /** [table] (evenly spaced over 0…1) at [x], between its two nearest entries. */
        fun sample(table: DoubleArray, x: Double): Double {
            val position = x.coerceIn(0.0, 1.0) * (table.size - 1)
            val lower = floor(position).toInt().coerceIn(0, table.size - 1)
            val upper = minOf(table.size - 1, lower + 1)
            return table[lower] + (table[upper] - table[lower]) * (position - lower)
        }

        /** [table] (interleaved RGB as [table]) for [channel] 0…2 at [x], between its two nearest entries. */
        fun sample(table: FloatArray, channel: Int, x: Double): Double {
            val size = table.size / CHANNELS
            val position = x.coerceIn(0.0, 1.0) * (size - 1)
            val lower = floor(position).toInt().coerceIn(0, size - 1)
            val upper = minOf(size - 1, lower + 1)
            val a = table[lower * CHANNELS + channel]
            val b = table[upper * CHANNELS + channel]
            return a + (b - a) * (position - lower)
        }
    }
}
