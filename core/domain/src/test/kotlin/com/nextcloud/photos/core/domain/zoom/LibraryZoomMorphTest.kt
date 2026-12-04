/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryZoomMorphTest {
    private val viewport = MorphRect(0f, 0f, 1000f, 2000f)

    private fun rect(x: Float, y: Float, size: Float = 100f) = MorphRect(x, y, x + size, y + size)

    @Test
    fun sharedPhotosTravelClosestToTheFingersFirst() {
        val source = mapOf(1L to rect(0f, 0f), 2L to rect(800f, 1800f), 3L to rect(400f, 900f), 4L to rect(0f, 500f))
        val destination = mapOf(1L to rect(0f, 100f), 2L to rect(10f, 10f), 3L to rect(500f, 500f, 300f))
        val flights = LibraryZoomMorph.flights(source, destination, null, viewport, anchorX = 450f, anchorY = 950f)
        // 4 is not on the new level; 3 is under the fingers.
        assertEquals(listOf(3L, 1L, 2L), flights.map { it.source })
        assertEquals(ZoomFlight(3, 3, rect(400f, 900f), rect(500f, 500f, 300f)), flights[0])
        assertTrue(flights.none { it.crossFades })
    }

    @Test
    fun onlyPhotosOnScreenTravelAndAtMostTheLimit() {
        val source = (1L..100L).associateWith { rect(it * 10f, it * 30f) }
        val destination = (1L..100L).associateWith { rect(0f, it * 25f, 50f) }
        val flights = LibraryZoomMorph.flights(source, destination, null, viewport, 0f, 0f)
        assertEquals(LibraryZoomMorph.MAXIMUM_FLIGHTS, flights.size)
        assertEquals((1L..24L).toList(), flights.map { it.source })
        // Off screen on one side, or too small to see.
        val off = LibraryZoomMorph.flights(
            mapOf(1L to rect(0f, 2100f), 2L to rect(0f, 0f), 3L to MorphRect(0f, 0f, 0.2f, 0.2f)),
            mapOf(1L to rect(0f, 0f), 2L to rect(0f, -500f), 3L to rect(0f, 0f)),
            null,
            viewport,
            0f,
            0f,
        )
        assertTrue(off.isEmpty())
        assertTrue(LibraryZoomMorph.flights(source, destination, null, viewport, 0f, 0f, limit = 0).isEmpty())
    }

    @Test
    fun theHeroTravelsEvenWhenItsPhotoChanges() {
        // A year card (key 1) opens its month, whose key photo is 7.
        val source = mapOf(1L to rect(0f, 0f, 400f), 2L to rect(0f, 500f, 400f))
        val destination = mapOf(7L to rect(0f, 0f, 200f), 2L to rect(200f, 0f, 200f))
        val flights = LibraryZoomMorph.flights(source, destination, 1L to 7L, viewport, 0f, 0f)
        assertEquals(ZoomFlight(1, 7, rect(0f, 0f, 400f), rect(0f, 0f, 200f)), flights.first())
        assertTrue(flights.first().crossFades)
        assertEquals(listOf(1L, 2L), flights.map { it.source })
        // Not twice when its photo travels anyway, and it takes the last place when the flights are full.
        assertEquals(
            1,
            LibraryZoomMorph.flights(source, destination + (1L to rect(0f, 0f)), 1L to 7L, viewport, 0f, 0f).count {
                it.source ==
                    1L
            },
        )
        val full = LibraryZoomMorph.flights(source, destination, 1L to 7L, viewport, 0f, 0f, limit = 1)
        assertEquals(listOf(1L), full.map { it.source })
    }

    @Test
    fun framesAndTiming() {
        val flight = ZoomFlight(1, 1, rect(0f, 0f, 100f), MorphRect(100f, 200f, 400f, 400f))
        assertEquals(rect(0f, 0f, 100f), flight.frame(0f))
        assertEquals(MorphRect(50f, 100f, 250f, 250f), flight.frame(0.5f))
        assertEquals(MorphRect(100f, 200f, 400f, 400f), flight.frame(1f))

        val style = LibraryZoomMorph.style(reducedMotion = false)
        assertEquals(ZoomMorphStyle.FLIGHTS, style)
        assertEquals(LibraryZoomMorph.FLIGHT_MS, LibraryZoomMorph.durationMs(style))
        assertEquals(0.5f, LibraryZoomMorph.levelFraction(190f, style), 1e-6f)
        assertEquals(1f, LibraryZoomMorph.levelFraction(400f, style), 0f)
        assertEquals(0.5f, LibraryZoomMorph.flightFraction(220f), 1e-6f)
        assertEquals(0f, LibraryZoomMorph.flightFraction(-5f), 0f)
        val plain = LibraryZoomMorph.style(reducedMotion = true)
        assertEquals(ZoomMorphStyle.CROSS_FADE, plain)
        assertEquals(LibraryZoomMorph.CROSS_FADE_MS, LibraryZoomMorph.durationMs(plain))
        assertEquals(0.5f, LibraryZoomMorph.levelFraction(100f, plain), 1e-6f)
    }

    @Test
    fun levelsScaleAroundTheFingers() {
        // Zooming in: the old level grows away, the new one grows into place.
        assertEquals(1f, LibraryZoomMorph.levelScale(0f, zoomedIn = true, incoming = false), 1e-6f)
        assertEquals(1.06f, LibraryZoomMorph.levelScale(1f, zoomedIn = true, incoming = false), 1e-6f)
        assertEquals(0.94f, LibraryZoomMorph.levelScale(0f, zoomedIn = true, incoming = true), 1e-6f)
        assertEquals(1f, LibraryZoomMorph.levelScale(1f, zoomedIn = true, incoming = true), 1e-6f)
        // Zooming out: the other way.
        assertEquals(0.94f, LibraryZoomMorph.levelScale(1f, zoomedIn = false, incoming = false), 1e-6f)
        assertEquals(1.03f, LibraryZoomMorph.levelScale(0.5f, zoomedIn = false, incoming = true), 1e-6f)
    }

    @Test
    fun cornerRadii() {
        assertEquals(14f, LibraryZoomMorph.cornerRadiusDp(LibraryZoomLevel.YEARS), 0f)
        assertEquals(10f, LibraryZoomMorph.cornerRadiusDp(LibraryZoomLevel.MONTHS), 0f)
        assertEquals(0f, LibraryZoomMorph.cornerRadiusDp(LibraryZoomLevel.DAYS), 0f)
        assertEquals(0f, LibraryZoomMorph.cornerRadiusDp(LibraryZoomLevel.ALL), 0f)
    }
}
