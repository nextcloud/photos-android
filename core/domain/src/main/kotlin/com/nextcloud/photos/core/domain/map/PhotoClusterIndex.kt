/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.map

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A geotagged photo of the map (MP-1); [time] is when it was taken (epoch seconds), the newest is a cluster's cover.
 * [etag] is carried along for the cover's preview.
 */
data class MapPoint(val id: Long, val latitude: Double, val longitude: Double, val time: Long, val etag: String = "")

/**
 * A marker of the map: the photos within a marker's reach at the camera's zoom. [longitude] lies in the visible
 * stretch of the world (it can be beyond ±180° where the map repeats the world). [cover] is the newest photo.
 */
data class PhotoCluster(
    /** Stable while the zoom level and the photos stay; for [PhotoClusterIndex.photos]. */
    val key: ClusterKey,
    val latitude: Double,
    val longitude: Double,
    val count: Int,
    val cover: Long,
    val coverEtag: String = "",
)

/** A cluster of one zoom level. */
data class ClusterKey(val zoom: Int, val index: Int)

/**
 * The clustering of the map's markers (SPEC §7.8 MP-1), supercluster-style: the photos are merged greedily into
 * clusters of [radius] map units for every zoom level from [maxZoom] down to 0, once when the index is built; a camera
 * move then only looks up the clusters of its zoom in the visible area (a grid of the level's tiles). Built in well
 * under a second for 50 000 photos; a look-up takes a few milliseconds.
 *
 * Map units: the world is 512 units wide at zoom 0 and twice as wide at each further level (MapLibre's dp at that
 * zoom), so a [radius] of 64 keeps markers of about 64 dp from covering each other.
 */
class PhotoClusterIndex(
    points: List<MapPoint>,
    private val radius: Double = DEFAULT_RADIUS,
    val maxZoom: Int = DEFAULT_MAX_ZOOM,
) {
    private val ids = LongArray(points.size) { points[it].id }
    private val etags = Array(points.size) { points[it].etag }
    private val latitudes = DoubleArray(points.size) { points[it].latitude }
    private val longitudes = DoubleArray(points.size) { points[it].longitude }

    /** The clusters of each level; level [maxZoom] + 1 holds the photos themselves. */
    private val levels: Array<Level>

    /** For each level, the cluster of each photo, for [photos]. */
    private val membership: Array<IntArray>

    val size: Int get() = ids.size

    init {
        val count = points.size
        val leaves = Level(
            x = DoubleArray(count) { lonToX(points[it].longitude) },
            y = DoubleArray(count) { latToY(points[it].latitude) },
            count = IntArray(count) { 1 },
            cover = IntArray(count) { it },
            coverTime = LongArray(count) { points[it].time },
            zoom = maxZoom + 1,
        )
        val built = arrayOfNulls<Level>(maxZoom + 2)
        val parents = arrayOfNulls<IntArray>(maxZoom + 2)
        built[maxZoom + 1] = leaves
        var below = leaves
        for (zoom in maxZoom downTo 0) {
            val (level, parent) = cluster(below, zoom)
            built[zoom] = level
            parents[zoom + 1] = parent
            below = level
        }
        levels = Array(maxZoom + 2) { requireNotNull(built[it]) }
        membership = Array(maxZoom + 2) { IntArray(0) }
        membership[maxZoom + 1] = IntArray(count) { it }
        for (zoom in maxZoom downTo 0) {
            val parent = requireNotNull(parents[zoom + 1])
            val previous = membership[zoom + 1]
            membership[zoom] = IntArray(count) { parent[previous[it]] }
        }
    }

    /**
     * The markers for a camera at [zoom] (fractional zooms use the level below) showing the area from [west] to
     * [east] and from [south] to [north]. West and east may lie beyond ±180° where the map repeats the world.
     */
    fun clusters(west: Double, south: Double, east: Double, north: Double, zoom: Double): List<PhotoCluster> {
        if (ids.isEmpty()) return emptyList()
        val z = floor(zoom).toInt().coerceIn(0, maxZoom + 1)
        val level = levels[z]
        val top = latToY(min(north, MAX_LATITUDE))
        val bottom = latToY(max(south, -MAX_LATITUDE))
        val result = ArrayList<PhotoCluster>()
        if (east - west >= FULL_CIRCLE) {
            level.query(0.0, top, 1.0, bottom) { result += marker(level, z, it, worldOffset = 0) }
            return result
        }
        // Each copy of the world the view touches, with the markers moved into that copy.
        val firstWorld = floor((west + HALF_CIRCLE) / FULL_CIRCLE).toInt()
        val lastWorld = floor((east + HALF_CIRCLE) / FULL_CIRCLE).toInt()
        for (world in firstWorld..lastWorld) {
            val left = max(0.0, lonToX(west - world * FULL_CIRCLE, clamp = false))
            val right = min(1.0, lonToX(east - world * FULL_CIRCLE, clamp = false))
            if (left > right) continue
            level.query(left, top, right, bottom) { result += marker(level, z, it, world) }
        }
        return result
    }

    /** The ids of the photos of a cluster [clusters] returned. */
    fun photos(key: ClusterKey): List<Long> {
        val assigned = membership.getOrNull(key.zoom) ?: return emptyList()
        val result = ArrayList<Long>()
        for (point in assigned.indices) if (assigned[point] == key.index) result += ids[point]
        return result
    }

    /**
     * The smallest rectangle around the photos of a cluster: (west, south, east, north), longitudes within ±180°;
     * null for an unknown cluster.
     */
    fun bounds(key: ClusterKey): DoubleArray? {
        val assigned = membership.getOrNull(key.zoom) ?: return null
        var west = Double.MAX_VALUE
        var south = Double.MAX_VALUE
        var east = -Double.MAX_VALUE
        var north = -Double.MAX_VALUE
        for (point in assigned.indices) {
            if (assigned[point] != key.index) continue
            west = min(west, longitudes[point])
            east = max(east, longitudes[point])
            south = min(south, latitudes[point])
            north = max(north, latitudes[point])
        }
        return if (west > east) null else doubleArrayOf(west, south, east, north)
    }

    private fun marker(level: Level, zoom: Int, index: Int, worldOffset: Int) = PhotoCluster(
        key = ClusterKey(zoom, index),
        latitude = yToLat(level.y[index]),
        longitude = xToLon(level.x[index]) + worldOffset * FULL_CIRCLE,
        count = level.count[index],
        cover = ids[level.cover[index]],
        coverEtag = etags[level.cover[index]],
    )

    /** Merges the clusters of [below] that lie within the radius of this [zoom] into new ones; newest first. */
    private fun cluster(below: Level, zoom: Int): Pair<Level, IntArray> {
        val reach = radius / (TILE_SIZE * (1 shl zoom))
        val grid = CellGrid(below.x, below.y, reach)
        val parent = IntArray(below.size) { -1 }
        val order = (0 until below.size).sortedByDescending { below.coverTime[it] }
        val x = ArrayList<Double>()
        val y = ArrayList<Double>()
        val count = ArrayList<Int>()
        val cover = ArrayList<Int>()
        val coverTime = ArrayList<Long>()
        for (seed in order) {
            if (parent[seed] >= 0) continue
            val index = count.size
            var weight = 0
            var sumX = 0.0
            var sumY = 0.0
            grid.near(below.x[seed], below.y[seed], reach) { other ->
                if (parent[other] < 0) {
                    parent[other] = index
                    val n = below.count[other]
                    weight += n
                    sumX += below.x[other] * n
                    sumY += below.y[other] * n
                }
            }
            x += sumX / weight
            y += sumY / weight
            count += weight
            // The seed is the newest one not yet in a cluster, so it carries the newest cover.
            cover += below.cover[seed]
            coverTime += below.coverTime[seed]
        }
        val level = Level(
            x = x.toDoubleArray(),
            y = y.toDoubleArray(),
            count = count.toIntArray(),
            cover = cover.toIntArray(),
            coverTime = coverTime.toLongArray(),
            zoom = zoom,
        )
        return level to parent
    }

    /** The clusters of one zoom level, with a grid of the level's map tiles for look-ups. */
    private class Level(
        val x: DoubleArray,
        val y: DoubleArray,
        val count: IntArray,
        val cover: IntArray,
        val coverTime: LongArray,
        zoom: Int,
    ) {
        val size: Int get() = x.size
        private val grid = CellGrid(x, y, 1.0 / (1 shl min(zoom, MAX_GRID_ZOOM)))

        fun query(left: Double, top: Double, right: Double, bottom: Double, found: (Int) -> Unit) =
            grid.inside(left, top, right, bottom, found)
    }

    /** A hash grid of points in [0, 1]² with square cells of [cell]. */
    private class CellGrid(private val x: DoubleArray, private val y: DoubleArray, cell: Double) {
        private val cell = cell.coerceAtLeast(MIN_CELL)
        private val cells = HashMap<Long, IntArrayList>()

        init {
            for (i in x.indices) cells.getOrPut(key(column(x[i]), column(y[i]))) { IntArrayList() }.add(i)
        }

        private fun column(value: Double): Int = floor(value / cell).toInt()

        private fun key(column: Int, row: Int): Long = (column.toLong() shl Int.SIZE_BITS) or (row.toLong() and MASK)

        /** The points within [distance] of ([px], [py]). */
        fun near(px: Double, py: Double, distance: Double, found: (Int) -> Unit) {
            val squared = distance * distance
            inside(px - distance, py - distance, px + distance, py + distance) { i ->
                val dx = x[i] - px
                val dy = y[i] - py
                if (dx * dx + dy * dy <= squared) found(i)
            }
        }

        fun inside(left: Double, top: Double, right: Double, bottom: Double, found: (Int) -> Unit) {
            val columns = column(left)..column(right)
            val rows = column(top)..column(bottom)
            // A view much larger than the cells: walk the points instead of the empty cells.
            val within = { i: Int -> if (x[i] in left..right && y[i] in top..bottom) found(i) }
            if (columns.count().toLong() * rows.count() > cells.size) {
                cells.values.forEach { list -> list.forEach(within) }
                return
            }
            for (c in columns) {
                for (r in rows) cells[key(c, r)]?.forEach(within)
            }
        }
    }

    private class IntArrayList {
        private var items = IntArray(INITIAL_CAPACITY)
        private var size = 0

        fun add(value: Int) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = value
        }

        inline fun forEach(action: (Int) -> Unit) {
            for (i in 0 until size) action(items[i])
        }
    }

    companion object {
        const val DEFAULT_RADIUS = 64.0
        const val DEFAULT_MAX_ZOOM = 16
        private const val TILE_SIZE = 512.0
        private const val FULL_CIRCLE = 360.0
        private const val HALF_CIRCLE = 180.0
        private const val QUARTER_CIRCLE = 90.0
        private const val MAX_LATITUDE = 85.051129
        private const val MAX_GRID_ZOOM = 20
        private const val MIN_CELL = 1e-9
        private const val MASK = 0xFFFFFFFFL
        private const val INITIAL_CAPACITY = 4
        private const val QUARTER = 0.25
        private const val HALF = 0.5

        /** Web Mercator x in [0, 1] of a longitude. */
        internal fun lonToX(longitude: Double, clamp: Boolean = true): Double {
            val x = longitude / FULL_CIRCLE + HALF
            return if (clamp) x.coerceIn(0.0, 1.0) else x
        }

        /** Web Mercator y in [0, 1] (0 at the top) of a latitude. */
        internal fun latToY(latitude: Double): Double {
            val sine = sin(latitude * PI / HALF_CIRCLE)
            val y = HALF - QUARTER * ln((1 + sine) / (1 - sine)) / PI
            return y.coerceIn(0.0, 1.0)
        }

        internal fun xToLon(x: Double): Double = (x - HALF) * FULL_CIRCLE

        internal fun yToLat(y: Double): Double {
            val y2 = (HALF_CIRCLE - y * FULL_CIRCLE) * PI / HALF_CIRCLE
            return FULL_CIRCLE * atan(exp(y2)) / PI - QUARTER_CIRCLE
        }
    }
}
