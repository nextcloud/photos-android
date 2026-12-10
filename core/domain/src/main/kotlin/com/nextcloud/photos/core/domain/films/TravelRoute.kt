/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on Earth in degrees. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    companion object {
        private const val MAX_LATITUDE = 90.0
        private const val MAX_LONGITUDE = 180.0

        /** A usable coordinate: finite, in range, and not 0/0 (what cameras write without a fix); else null. */
        fun of(latitude: Double?, longitude: Double?): GeoPoint? {
            if (latitude == null || longitude == null) return null
            val inRange = abs(latitude) <= MAX_LATITUDE && abs(longitude) <= MAX_LONGITUDE
            val noFix = latitude == 0.0 && longitude == 0.0
            return GeoPoint(latitude, longitude).takeIf { inRange && !noFix }
        }
    }
}

/**
 * Where photos were taken one after the other, as stops and the distance between them (as photos-apple
 * `TravelRoute`): a trip film's map flights and the year in review's kilometres.
 */
object TravelRoute {
    /** Photos within this distance of a stop's first photo belong to the stop. */
    const val STOP_RADIUS_KM = 25.0

    /** A lone far-away photo between two photos of one stop taken within this many hours is a detour, not a stop. */
    const val DETOUR_HOURS = 6.0

    /** Mean Earth radius (IUGG). */
    private const val EARTH_RADIUS_KM = 6371.0088
    private const val HALF_CIRCLE_DEGREES = 180.0
    private const val MILLIS_PER_HOUR = 3_600_000.0

    /** One place the photos stayed at for a while; [members] index the points given to [stops]. */
    data class Stop(val centre: GeoPoint, val name: String?, val members: List<Int>, val start: Long, val end: Long)

    /** One located photo; [time] in epoch milliseconds. */
    data class Point(val location: GeoPoint, val time: Long, val name: String? = null)

    /** Great-circle distance in kilometres (haversine). */
    fun distance(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = a.latitude * PI / HALF_CIRCLE_DEGREES
        val lat2 = b.latitude * PI / HALF_CIRCLE_DEGREES
        val dLat = lat2 - lat1
        val dLon = (b.longitude - a.longitude) * PI / HALF_CIRCLE_DEGREES
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_KM * asin(min(1.0, sqrt(h)))
    }

    /**
     * The stops of photos in the order they were taken: consecutive photos within [radius] of the stop's first photo
     * form one stop. A single far-away photo within a few hours between two photos of the same stop is left out.
     */
    fun stops(points: List<Point>, radius: Double = STOP_RADIUS_KM): List<Stop> {
        val order = points.indices.sortedBy { points[it].time }
        val groups = mutableListOf<MutableList<Int>>()
        val anchors = mutableListOf<GeoPoint>()
        for (index in order) {
            val location = points[index].location
            val anchor = anchors.lastOrNull()
            if (anchor != null && distance(anchor, location) <= radius) {
                groups.last().add(index)
            } else {
                groups.add(mutableListOf(index))
                anchors.add(location)
            }
        }
        val merged = mutableListOf<MutableList<Int>>()
        val mergedAnchors = mutableListOf<GeoPoint>()
        var position = 0
        while (position < groups.size) {
            val group = groups[position]
            val previous = mergedAnchors.lastOrNull()
            val next = groups.getOrNull(position + 1)
            val detour = group.size == 1 && previous != null && next != null &&
                distance(previous, anchors[position + 1]) <= radius
            if (detour && next != null && isShortDetour(points, merged.last().last(), next.first())) {
                merged.last().addAll(groups[position + 1])
                position += 2
                continue
            }
            merged.add(group)
            mergedAnchors.add(anchors[position])
            position++
        }
        return merged.map { members -> stop(points, members) }
    }

    private fun isShortDetour(points: List<Point>, before: Int, after: Int): Boolean =
        (points[after].time - points[before].time) / MILLIS_PER_HOUR <= DETOUR_HOURS

    private fun stop(points: List<Point>, members: List<Int>): Stop {
        val latitude = members.sumOf { points[it].location.latitude } / members.size
        val longitude = members.sumOf { points[it].location.longitude } / members.size
        val counts = members.mapNotNull { points[it].name?.takeIf(String::isNotEmpty) }.groupingBy { it }.eachCount()
        val name = counts.entries.sortedWith(compareBy({ -it.value }, { it.key })).firstOrNull()?.key
        val times = members.map { points[it].time }
        return Stop(GeoPoint(latitude, longitude), name, members, times.min(), times.max())
    }

    /** Kilometres between consecutive stops, as the crow flies. */
    fun kilometres(stops: List<Stop>): Double = stops.zipWithNext().sumOf { (a, b) -> distance(a.centre, b.centre) }
}
