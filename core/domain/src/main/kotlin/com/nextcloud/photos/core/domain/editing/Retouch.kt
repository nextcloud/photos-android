/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A point of a removed object's stroke: fractions of the original's width and height from its top left. */
data class RetouchPoint(val x: Double, val y: Double)

/** A rectangle in fractions of a picture (origin top left). */
data class FractionRect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top
}

/**
 * One object removed with the Erase tool (SPEC §7.16, as iOS `RetouchStroke`, docs/EDIT-FORMAT.md §4.9): the recipe's
 * `retouch.strokes`, in the order they were removed. Coordinates are fractions of the original as it is shown upright
 * (EXIF orientation applied, before the recipe's geometry), origin top left, so the strokes fit any size.
 */
sealed interface RetouchStroke {
    /** The area the stroke covers, grown as it is filled in, in fractions of a picture of [width] × [height]. */
    fun bounds(width: Double, height: Double): FractionRect?

    /** The stroke in the recipe (EDIT-FORMAT §4.9). */
    fun toJson(): JsonObject

    /** Brushed by hand: a line through [points], [radius] wide on each side (a fraction of the shorter side). */
    data class Brush(val radius: Double, val points: List<RetouchPoint>) : RetouchStroke {
        override fun bounds(width: Double, height: Double): FractionRect? {
            if (width <= 0 || height <= 0 || points.isEmpty()) return null
            val short = min(width, height)
            val dx = radius * short / width
            val dy = radius * short / height
            return FractionRect(
                points.minOf { it.x } - dx,
                points.minOf { it.y } - dy,
                points.maxOf { it.x } + dx,
                points.maxOf { it.y } + dy,
            )
        }

        override fun toJson() = JsonObject(
            mapOf(
                BRUSH to JsonObject(
                    sortedMapOf(
                        RADIUS to JsonPrimitive(rounded(radius)),
                        POINTS to JsonArray(
                            points.map {
                                JsonArray(listOf(JsonPrimitive(rounded(it.x)), JsonPrimitive(rounded(it.y))))
                            },
                        ),
                    ),
                ),
            ),
        )
    }

    /**
     * An object picked by tapping it: a [width] × [height] bitmap over the whole picture (at most [MAX_SIDE] cells on
     * the long side) as run lengths, row by row from the top left, alternating not removed / removed and starting with
     * not removed. Rendering scales it up smoothly, cuts it at half and grows it by [grow] (of the shorter side).
     */
    data class Area(val width: Int, val height: Int, val runs: List<Int>, val grow: Double = DEFAULT_GROW) :
        RetouchStroke {
        /** The cells (0 or 255), row by row from the top; null when the runs do not fill the bitmap exactly. */
        val cells: ByteArray?
            get() {
                if (width <= 0 || height <= 0 || width.toLong() * height > MAX_CELLS) return null
                val total = width * height
                val cells = ByteArray(total)
                var at = 0
                var on = false
                for (run in runs) {
                    if (run < 0 || at + run > total) return null
                    if (on) cells.fill(ON, at, at + run)
                    at += run
                    on = !on
                }
                return cells.takeIf { at == total }
            }

        /** The removed cells' bounds as fractions of the picture, not grown; null when nothing is removed. */
        val cellBounds: FractionRect?
            get() {
                val cells = cells ?: return null
                var minX = width
                var minY = height
                var maxX = -1
                var maxY = -1
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        if (cells[y * width + x].toInt() == 0) continue
                        minX = min(minX, x)
                        maxX = max(maxX, x)
                        minY = min(minY, y)
                        maxY = max(maxY, y)
                    }
                }
                if (maxX < 0) return null
                return FractionRect(
                    minX.toDouble() / width,
                    minY.toDouble() / height,
                    (maxX + 1).toDouble() / width,
                    (maxY + 1).toDouble() / height,
                )
            }

        override fun bounds(width: Double, height: Double): FractionRect? {
            if (width <= 0 || height <= 0) return null
            val inner = cellBounds ?: return null
            val short = min(width, height)
            // Grown, and by one cell more for the smooth scaling of the bitmap.
            val dx = grow * short / width + 1.0 / this.width
            val dy = grow * short / height + 1.0 / this.height
            return FractionRect(inner.left - dx, inner.top - dy, inner.right + dx, inner.bottom + dy)
        }

        override fun toJson(): JsonObject {
            val fields = sortedMapOf<String, JsonElement>(
                WIDTH to JsonPrimitive(width),
                HEIGHT to JsonPrimitive(height),
                RUNS to JsonArray(runs.map(::JsonPrimitive)),
            )
            if (grow != DEFAULT_GROW) fields[GROW] = JsonPrimitive(rounded(grow))
            return JsonObject(mapOf(AREA to JsonObject(fields)))
        }
    }

    companion object {
        /**
         * How far a picked object is grown: masks follow the outline tightly, and the object's own edge pixels would
         * come back as a dark ghost of it (as iOS, 1.5 % of the shorter side).
         */
        const val DEFAULT_GROW = 0.015

        /** The long side of a picked object's bitmap. */
        const val MAX_SIDE = 192
        private const val MAX_CELLS = 1_000_000L
        private const val MAX_RADIUS = 0.5
        private const val MAX_GROW = 0.1
        private const val ON: Byte = -1
        private const val HALF = 128
        private const val BYTE = 0xFF
        private const val DECIMALS = 100_000.0

        private const val BRUSH = "brush"
        private const val AREA = "area"
        private const val RADIUS = "radius"
        private const val POINTS = "points"
        private const val WIDTH = "width"
        private const val HEIGHT = "height"
        private const val RUNS = "runs"
        private const val GROW = "grow"

        /** A brushed stroke, rounded as the recipe stores it (so one read back is the same stroke). */
        fun brush(radius: Double, points: List<RetouchPoint>): Brush =
            Brush(rounded(radius), points.map { RetouchPoint(rounded(it.x), rounded(it.y)) })

        /** A picked area, its [grow] rounded as the recipe stores it. */
        fun area(width: Int, height: Int, runs: List<Int>, grow: Double = DEFAULT_GROW): Area =
            Area(width, height, runs, rounded(grow))

        /**
         * An area from a mask (one byte per pixel, rows from the top): scaled down to at most [MAX_SIDE] cells, a cell
         * is removed when any of its pixels is at least half on. Null for an empty mask (as iOS `Area.from`).
         */
        @Suppress("ReturnCount")
        fun areaOf(mask: ByteArray, width: Int, height: Int, grow: Double = DEFAULT_GROW): Area? {
            if (width <= 0 || height <= 0 || mask.size < width * height) return null
            val scale = min(1.0, MAX_SIDE.toDouble() / max(width, height))
            val cellsWide = max(1, (width * scale).roundToInt())
            val cellsHigh = max(1, (height * scale).roundToInt())
            val cells = BooleanArray(cellsWide * cellsHigh)
            var any = false
            for (y in 0 until height) {
                val cy = min(cellsHigh - 1, y * cellsHigh / height)
                for (x in 0 until width) {
                    if ((mask[y * width + x].toInt() and BYTE) < HALF) continue
                    cells[cy * cellsWide + min(cellsWide - 1, x * cellsWide / width)] = true
                    any = true
                }
            }
            if (!any) return null
            val runs = mutableListOf<Int>()
            var current = false
            var length = 0
            for (cell in cells) {
                if (cell == current) {
                    length++
                } else {
                    runs += length
                    current = cell
                    length = 1
                }
            }
            runs += length
            return area(cellsWide, cellsHigh, runs, grow)
        }

        /** The strokes of a recipe's `retouch`: unknown kinds and broken strokes are skipped (as iOS). */
        fun strokesOf(json: JsonElement?): List<RetouchStroke> =
            ((json as? JsonObject)?.get("strokes") as? JsonArray).orEmpty().mapNotNull(::of)

        /** One stroke of a recipe; null for an unknown kind or a broken one. */
        fun of(json: JsonElement): RetouchStroke? {
            val fields = json as? JsonObject ?: return null
            (fields[BRUSH] as? JsonObject)?.let { return readBrush(it) }
            (fields[AREA] as? JsonObject)?.let { return readArea(it) }
            return null
        }

        @Suppress("ReturnCount")
        private fun readBrush(fields: JsonObject): Brush? {
            val radius = fields[RADIUS].number() ?: return null
            val pairs = fields[POINTS] as? JsonArray ?: return null
            val points = pairs.map { pair ->
                val values = pair as? JsonArray ?: return null
                val numbers = values.map { it.number() ?: return null }
                if (numbers.size != 2) return@map null
                RetouchPoint(numbers[0].coerceIn(0.0, 1.0), numbers[1].coerceIn(0.0, 1.0))
            }.filterNotNull()
            if (radius <= 0 || points.isEmpty()) return null
            return brush(min(MAX_RADIUS, radius), points)
        }

        @Suppress("ReturnCount")
        private fun readArea(fields: JsonObject): Area? {
            val width = fields[WIDTH].integer() ?: return null
            val height = fields[HEIGHT].integer() ?: return null
            val runs = (fields[RUNS] as? JsonArray ?: return null).map { it.integer() ?: return null }
            val grow = fields[GROW].number()?.coerceIn(0.0, MAX_GROW) ?: DEFAULT_GROW
            return area(width, height, runs, grow).takeIf { it.cells != null }
        }

        /** Five decimals: a tenth of a pixel of a 100-megapixel photo, and a short file (as iOS). */
        fun rounded(value: Double): Double = (value * DECIMALS).roundToLong() / DECIMALS

        private fun JsonElement?.number(): Double? =
            (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

        private fun JsonElement?.integer(): Int? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.let { value ->
            value.intOrNull ?: value.doubleOrNull?.takeIf { it.isFinite() && it % 1.0 == 0.0 }?.toInt()
        }
    }
}
