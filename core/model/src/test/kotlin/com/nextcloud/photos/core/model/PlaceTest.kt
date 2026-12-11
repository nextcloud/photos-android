/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PlaceTest {
    @Test
    fun withoutCountriesPlacesAreOneGroupByCount() {
        val places = listOf(Place("Berlin", 3), Place("Lisbon", 8), Place("Aachen", 3))

        val groups = Places.grouped(places, Locale.ENGLISH)

        assertEquals(1, groups.size)
        assertNull(groups.single().code)
        assertEquals(listOf("Lisbon", "Aachen", "Berlin"), groups.single().places.map { it.name })
    }

    @Test
    fun withCountriesPlacesAreGroupedByCountryNameWithOtherLast() {
        val places = listOf(
            Place("Porto", 2, countryCode = "PT"),
            Place("Berlin", 3, countryCode = "de"),
            Place("Nowhere", 9, countryCode = ""),
            Place("Lisbon", 8, countryCode = "PT"),
        )

        val groups = Places.grouped(places, Locale.ENGLISH)

        assertEquals(listOf("DE", "PT", null), groups.map { it.code })
        assertEquals(listOf("Lisbon", "Porto"), groups[1].places.map { it.name })
        assertEquals("Germany", Places.countryName("DE", Locale.ENGLISH))
        assertEquals("Deutschland", Places.countryName("DE", Locale.GERMAN))
    }

    @Test
    fun areaKeepsItsPhotosAndTimeRange() {
        val area = MapArea(west = -10.0, south = 38.0, east = -9.0, north = 39.0, from = 100, to = 200)

        assertTrue(area.contains(38.72, -9.14, 150))
        assertFalse(area.contains(38.72, -9.14, 200))
        assertFalse(area.contains(40.0, -9.14, 150))
        assertEquals(area, MapArea.decode(area.encode()))
        assertEquals(MapArea(1.0, 2.0, 3.0, 4.0), MapArea.decode(MapArea(1.0, 2.0, 3.0, 4.0).encode()))
        assertNull(MapArea.decode("nonsense"))
    }

    @Test
    fun areaOfAViewAcrossTheAntimeridian() {
        val area = MapArea.ofView(west = 170.0, south = -20.0, east = 190.0, north = 0.0, from = null, to = null)

        assertEquals(170.0, area.west, 0.0)
        assertEquals(-170.0, area.east, 0.0)
        assertTrue(area.contains(-10.0, 179.0, 0))
        assertTrue(area.contains(-10.0, -175.0, 0))
        assertFalse(area.contains(-10.0, 0.0, 0))
        val world = MapArea.ofView(-300.0, -80.0, 200.0, 80.0, null, null)
        assertEquals(-180.0, world.west, 0.0)
        assertEquals(180.0, world.east, 0.0)
    }

    @Test
    fun selectionsSurviveSavedState() {
        val place = MapSelection.OfPlace("São Paulo: Centro")
        val area = MapSelection.OfArea(MapArea(-10.0, 38.0, -9.0, 39.0, from = 1, to = 2))

        assertEquals(place, MapSelection.decode(place.encode()))
        assertEquals(area, MapSelection.decode(area.encode()))
        val country = MapSelection.OfCountry("PT")
        val year = MapSelection.OfCountry("PT", from = 1_546_300_800, to = 1_577_836_800)
        assertEquals(country, MapSelection.decode(country.encode()))
        assertEquals(year, MapSelection.decode(year.encode()))
        assertNull(MapSelection.decode("country:"))
        assertNull(MapSelection.decode("memory:1"))
    }
}
