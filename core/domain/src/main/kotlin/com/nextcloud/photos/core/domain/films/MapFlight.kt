/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** A point of a map picture: 0…1 across and down from the top left. */
data class MapPoint(val x: Double, val y: Double)

/** The region a map flight's picture shows, in degrees. */
data class MapRegion(val centre: GeoPoint, val latitudeSpan: Double, val longitudeSpan: Double)

/**
 * The camera and the plane of a trip film's flight between two stops (as photos-apple `MapFlight`): the camera starts
 * close over the first stop, pulls back until both are in view and comes down over the second, while the route is
 * drawn as an arc. Positions are in the map picture's coordinates.
 */
object MapFlight {
    /** How close the camera is over a stop, compared with the whole map. */
    const val CLOSE_ZOOM = 1.8

    private const val MARGIN = 1.8
    private const val SMALLEST_SPAN = 0.3
    private const val SMALLEST_SQUEEZE = 0.2
    private const val LARGEST_LATITUDE_SPAN = 170.0
    private const val LARGEST_LONGITUDE_SPAN = 350.0
    private const val HALF_CIRCLE_DEGREES = 180.0
    private const val WAIT = 0.15
    private const val TRAVEL = 0.7
    private const val BOW = 0.2
    private const val LIFT = 0.04
    private const val HALF = 0.5

    /** Both stops with a margin, never smaller than a city, with the frame's [aspect] (width / height). */
    fun region(from: GeoPoint, to: GeoPoint, aspect: Double): MapRegion {
        val centre = GeoPoint((from.latitude + to.latitude) / 2, (from.longitude + to.longitude) / 2)
        val squeeze = max(SMALLEST_SQUEEZE, cos(centre.latitude * PI / HALF_CIRCLE_DEGREES))
        var latitudeSpan = max(abs(from.latitude - to.latitude) * MARGIN, SMALLEST_SPAN)
        var longitudeSpan = max(abs(from.longitude - to.longitude) * MARGIN, SMALLEST_SPAN)
        if (longitudeSpan * squeeze / latitudeSpan < aspect) {
            longitudeSpan = latitudeSpan * aspect / squeeze
        } else {
            latitudeSpan = longitudeSpan * squeeze / aspect
        }
        return MapRegion(centre, min(latitudeSpan, LARGEST_LATITUDE_SPAN), min(longitudeSpan, LARGEST_LONGITUDE_SPAN))
    }

    /** Where [point] is in the picture of [region] (linear in degrees, good enough for a trip's span). */
    fun position(point: GeoPoint, region: MapRegion): MapPoint = MapPoint(
        HALF + (point.longitude - region.centre.longitude) / region.longitudeSpan,
        HALF - (point.latitude - region.centre.latitude) / region.latitudeSpan,
    )

    /** The camera's window at [progress] (0…1). */
    fun camera(progress: Double, from: MapPoint, to: MapPoint, still: Boolean): FilmCrop {
        val whole = FilmCrop.FULL
        if (still) return whole
        val start = KenBurns.window(whole, CLOSE_ZOOM, FilmCrop(from.x, from.y, 0.0, 0.0))
        val end = KenBurns.window(whole, CLOSE_ZOOM, FilmCrop(to.x, to.y, 0.0, 0.0))
        val value = progress.coerceIn(0.0, 1.0)
        return if (value < HALF) {
            start.interpolated(whole, KenBurns.ease(value * 2))
        } else {
            whole.interpolated(end, KenBurns.ease((value - HALF) * 2))
        }
    }

    /** How far along the route the plane is at [progress]: it waits a moment at both ends. */
    fun travelled(progress: Double): Double = KenBurns.ease(((progress - WAIT) / TRAVEL).coerceIn(0.0, 1.0))

    /** A point of the route's arc ([amount] 0…1): a quadratic curve bowing to the side by a fifth of its length. */
    fun point(amount: Double, from: MapPoint, to: MapPoint): MapPoint {
        val controlX = (from.x + to.x) / 2 - (to.y - from.y) * BOW
        val controlY = (from.y + to.y) / 2 + (to.x - from.x) * BOW - LIFT
        val t = amount.coerceIn(0.0, 1.0)
        val a = (1 - t) * (1 - t)
        val b = 2 * (1 - t) * t
        val c = t * t
        return MapPoint(a * from.x + b * controlX + c * to.x, a * from.y + b * controlY + c * to.y)
    }
}
