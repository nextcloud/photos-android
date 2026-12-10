/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TravelRouteTest {
    private val hour = 3_600_000L

    @Test
    fun nearbyPhotosAreOneStopAndALoneDetourIsLeftOut() {
        val lisbon = GeoPoint(38.72, -9.14)
        val porto = GeoPoint(41.15, -8.61)
        val points = listOf(
            TravelRoute.Point(lisbon, 0, "Lisbon"),
            TravelRoute.Point(GeoPoint(38.73, -9.15), hour, "Lisbon"),
            TravelRoute.Point(porto, 2 * hour),
            TravelRoute.Point(lisbon, 3 * hour, "Belém"),
            TravelRoute.Point(porto, 48 * hour, "Porto"),
        )
        val stops = TravelRoute.stops(points)
        assertEquals(2, stops.size)
        assertEquals(listOf(0, 1, 3), stops[0].members)
        assertEquals("Lisbon", stops[0].name)
        assertEquals(274.0, TravelRoute.kilometres(stops), 5.0)
    }

    @Test
    fun coordinatesWithoutAFixAreNotPlaces() {
        assertNull(GeoPoint.of(0.0, 0.0))
        assertNull(GeoPoint.of(91.0, 0.0))
        assertNull(GeoPoint.of(null, 1.0))
        assertEquals(GeoPoint(1.0, 2.0), GeoPoint.of(1.0, 2.0))
    }
}
