/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A point on the earth in degrees (WGS 84, as in EXIF and on the server), as iOS `GeoCoordinate`. */
data class GeoCoordinate(val latitude: Double, val longitude: Double) {
    /** A usable coordinate: in range, finite, and not 0/0 (what broken GPS tags say). */
    val isValid: Boolean
        get() = latitude.isFinite() && longitude.isFinite() && abs(latitude) <= MAX_LATITUDE &&
            abs(longitude) <= MAX_LONGITUDE && !(latitude == 0.0 && longitude == 0.0)

    /** Great-circle distance in metres (haversine). */
    fun distance(other: GeoCoordinate): Double {
        val phi1 = Math.toRadians(latitude)
        val phi2 = Math.toRadians(other.latitude)
        val deltaPhi = phi2 - phi1
        val deltaLambda = Math.toRadians(other.longitude - longitude)
        val a = sin(deltaPhi / 2) * sin(deltaPhi / 2) +
            cos(phi1) * cos(phi2) * sin(deltaLambda / 2) * sin(deltaLambda / 2)
        return 2 * EARTH_RADIUS * atan2(sqrt(a), sqrt(max(0.0, 1 - a)))
    }

    companion object {
        /** Mean earth radius in metres (IUGG). */
        const val EARTH_RADIUS = 6_371_008.8
        const val MAX_LATITUDE = 90.0
        const val MAX_LONGITUDE = 180.0

        /** The middle of some coordinates (their mean, also across the antimeridian); null for none. */
        fun center(coordinates: List<GeoCoordinate>): GeoCoordinate? =
            GeoCentroid().apply { coordinates.forEach { add(it) } }.value
    }
}

/** The mean of some coordinates, also across the antimeridian (longitudes are unwrapped around the first one). */
class GeoCentroid {
    private var latitude = 0.0
    private var longitude = 0.0
    private var reference: Double? = null
    var count = 0
        private set

    fun add(coordinate: GeoCoordinate, weight: Int = 1) {
        var lon = coordinate.longitude
        val ref = reference
        if (ref != null) {
            if (lon - ref > HALF_TURN) {
                lon -= FULL_TURN
            } else if (ref - lon > HALF_TURN) {
                lon += FULL_TURN
            }
        } else {
            reference = lon
        }
        latitude += coordinate.latitude * weight
        longitude += lon * weight
        count += weight
    }

    val value: GeoCoordinate?
        get() {
            if (count <= 0) return null
            var lon = longitude / count
            if (lon > HALF_TURN) {
                lon -= FULL_TURN
            } else if (lon < -HALF_TURN) {
                lon += FULL_TURN
            }
            return GeoCoordinate(latitude / count, lon)
        }

    private companion object {
        const val HALF_TURN = 180.0
        const val FULL_TURN = 360.0
    }
}

/**
 * Buckets coordinates into cells at least [radius] metres wide, so that everything within [radius] of a point is in
 * its cell or the eight around it (as iOS `GeoGrid`). Cells of a row of latitude get wider in degrees towards the
 * poles.
 */
class GeoGrid<V>(radius: Double) {
    data class Key(val row: Int, val column: Int)

    /** One degree of latitude is 111.2 km everywhere. */
    val cellDegrees: Double = max(radius / METRES_PER_DEGREE, MIN_DEGREES)
    private val cells = HashMap<Key, MutableList<V>>()

    fun row(latitude: Double): Int = floor((latitude + QUARTER_TURN) / cellDegrees).toInt()

    /**
     * The number of cells of a row: as many as fit when each is at least `radius` wide at the row's edge nearest the
     * pole. They divide the circle evenly, so the cells on both sides of the antimeridian are as wide as the others.
     */
    fun columns(row: Int): Int {
        val edge =
            min(QUARTER_TURN, max(abs(row * cellDegrees - QUARTER_TURN), abs((row + 1) * cellDegrees - QUARTER_TURN)))
        val scale = cos(Math.toRadians(edge))
        if (scale < MIN_SCALE) return 1
        return max(1, floor(FULL_TURN / (cellDegrees / scale)).toInt())
    }

    private fun columnDegrees(row: Int): Double = FULL_TURN / columns(row)

    /** The column of a longitude in a row; columns wrap around at the antimeridian. */
    fun column(longitude: Double, row: Int): Int {
        val columns = columns(row)
        val raw = floor((longitude + HALF_TURN) / columnDegrees(row)).toInt()
        return Math.floorMod(raw, columns)
    }

    fun key(coordinate: GeoCoordinate): Key {
        val row = row(coordinate.latitude)
        return Key(row, column(coordinate.longitude, row))
    }

    fun insert(value: V, coordinate: GeoCoordinate) {
        cells.getOrPut(key(coordinate)) { mutableListOf() } += value
    }

    /**
     * The values in the cells around a coordinate (a superset of those within `radius`), also across the
     * antimeridian.
     */
    fun candidates(coordinate: GeoCoordinate): List<V> {
        val center = row(coordinate.latitude)
        val result = mutableListOf<V>()
        for (row in center - 1..center + 1) {
            val columns = columns(row)
            val column = column(coordinate.longitude, row)
            val seen = mutableSetOf<Int>()
            for (offset in -1..1) {
                val wrapped = Math.floorMod(column + offset, columns)
                if (!seen.add(wrapped)) continue
                cells[Key(row, wrapped)]?.let { result += it }
            }
        }
        return result
    }

    private companion object {
        const val METRES_PER_DEGREE = 111_195.0
        const val MIN_DEGREES = 1e-6
        const val MIN_SCALE = 1e-3
        const val QUARTER_TURN = 90.0
        const val HALF_TURN = 180.0
        const val FULL_TURN = 360.0
    }
}

/**
 * What travel and "Then and now" need to know about a geotagged photo: a few columns of the index (as iOS
 * `LocatedItem`).
 *
 * @param timestamp capture time, epoch seconds
 * @param place the server's place name (`nc:metadata-photos-place`), e.g. "Lisbon"
 * @param countryCode ISO 3166 country code from the server (`nc:metadata-photos-place-country`), e.g. "PT"
 */
class LocatedItem(
    val fileId: Long,
    val timestamp: Long,
    val coordinate: GeoCoordinate,
    place: String? = null,
    countryCode: String? = null,
    val isFavorite: Boolean = false,
) {
    val place: String? = place?.takeIf { it.isNotEmpty() }
    val countryCode: String? = countryCode?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
}

/** The most frequent of some names (ties: alphabetically first), null when there are none. */
fun mostFrequent(names: Iterable<String?>): String? = names.filterNotNull().groupingBy { it }.eachCount()
    .entries.minWithOrNull(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })?.key
