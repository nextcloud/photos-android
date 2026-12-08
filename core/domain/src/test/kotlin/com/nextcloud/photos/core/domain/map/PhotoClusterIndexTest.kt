/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The map's marker clustering (MP-1). */
class PhotoClusterIndexTest {
    private val lisbon = listOf(
        MapPoint(1, 38.7223, -9.1393, time = 100),
        MapPoint(2, 38.7230, -9.1400, time = 300),
        MapPoint(3, 38.7210, -9.1380, time = 200),
    )
    private val berlin = MapPoint(4, 52.52, 13.405, time = 50)
    private val tokyo = MapPoint(5, 35.6762, 139.6503, time = 400)

    private fun world(index: PhotoClusterIndex, zoom: Double) = index.clusters(-180.0, -85.0, 180.0, 85.0, zoom)

    @Test
    fun nearbyPhotosMergeWithTheirCountAndNewestCover() {
        val index = PhotoClusterIndex(lisbon + berlin + tokyo)

        val clusters = world(index, 5.0).sortedBy { it.longitude }

        assertEquals(listOf(3, 1, 1), clusters.map { it.count })
        assertEquals(listOf(2L, 4L, 5L), clusters.map { it.cover })
        val city = clusters.first()
        assertEquals(38.72, city.latitude, 0.01)
        assertEquals(-9.14, city.longitude, 0.01)
        assertEquals(listOf(1L, 2L, 3L), index.photos(city.key).sorted())
        val bounds = index.bounds(city.key)!!
        assertEquals(listOf(-9.1400, 38.7210, -9.1380, 38.7230), bounds.toList())
    }

    @Test
    fun zoomingOutMergesMoreAndZoomingInSplits() {
        val index = PhotoClusterIndex(lisbon + berlin + tokyo)

        // Lisbon and Berlin are about 2300 km apart: one marker when the whole of Europe is a few dp wide.
        assertEquals(listOf(4, 1), world(index, 0.0).map { it.count }.sortedDescending())
        // Beyond the last level every photo is a marker of its own.
        assertEquals(5, world(index, 18.0).size)
        assertTrue(world(index, 18.0).all { it.count == 1 })
    }

    @Test
    fun onlyTheVisibleAreaIsReturned() {
        val index = PhotoClusterIndex(lisbon + berlin + tokyo)

        val europe = index.clusters(west = -15.0, south = 30.0, east = 30.0, north = 60.0, zoom = 6.0)

        assertEquals(setOf(2L, 4L), europe.map { it.cover }.toSet())
    }

    @Test
    fun markersFollowTheRepeatedWorld() {
        val index = PhotoClusterIndex(listOf(tokyo))

        // A view across the antimeridian, with continuous longitudes as MapLibre gives them.
        val pacific = index.clusters(west = 120.0, south = 0.0, east = 250.0, north = 60.0, zoom = 3.0)
        assertEquals(139.65, pacific.single().longitude, 0.01)
        val nextWorld = index.clusters(west = 400.0, south = 0.0, east = 600.0, north = 60.0, zoom = 3.0)
        assertEquals(139.65 + 360, nextWorld.single().longitude, 0.01)
    }

    @Test
    fun emptyIndexHasNoMarkers() {
        val index = PhotoClusterIndex(emptyList())

        assertTrue(world(index, 3.0).isEmpty())
        assertEquals(0, index.size)
    }

    @Test
    fun clusteringStaysFastFor50000Photos() {
        val random = Random(SEED)
        val points = List(PHOTOS) {
            // Mostly around a few cities, some anywhere.
            val city = CITIES[random.nextInt(CITIES.size)]
            MapPoint(
                id = it.toLong(),
                latitude = city.first + random.nextDouble(-SPREAD, SPREAD),
                longitude = city.second + random.nextDouble(-SPREAD, SPREAD),
                time = random.nextLong(0, YEARS_SECONDS),
            )
        }
        val index = PhotoClusterIndex(points)
        // Warm up the JIT, then measure camera moves at every zoom (SPEC §13: < 200 ms per move).
        repeat(WARM_UP) { world(index, (it % ZOOMS).toDouble()) }
        for (zoom in 0 until ZOOMS) {
            val started = System.nanoTime()
            val clusters = index.clusters(-20.0, 30.0, 30.0, 60.0, zoom.toDouble())
            val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
            assertTrue("zoom $zoom took $millis ms", millis < BUDGET_MS)
            assertTrue(clusters.sumOf { it.count } <= PHOTOS)
        }
        assertEquals(PHOTOS, world(index, 0.0).sumOf { it.count })
    }

    private companion object {
        const val SEED = 7
        const val PHOTOS = 50_000
        const val SPREAD = 0.5
        const val YEARS_SECONDS = 10L * 365 * 24 * 3600
        const val WARM_UP = 40
        const val ZOOMS = 18
        const val NANOS_PER_MILLI = 1_000_000
        const val BUDGET_MS = 200
        val CITIES = listOf(38.72 to -9.14, 52.52 to 13.40, 48.85 to 2.35, 41.39 to 2.17, 35.68 to 139.65)
    }
}
