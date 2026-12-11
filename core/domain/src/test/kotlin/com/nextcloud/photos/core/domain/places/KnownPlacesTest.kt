/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownPlacesTest {
    private fun photo(id: Long, latitude: Double, longitude: Double, place: String?, country: String? = null) =
        LocatedItem(id, id, GeoCoordinate(latitude, longitude), place, country)

    private val places = KnownPlaces.from(
        listOf(
            photo(1, 38.72, -9.14, "Lisbon", "pt"),
            photo(2, 38.73, -9.13, "Lisbon", "PT"),
            // One photo with the same name far away does not move the place.
            photo(3, 10.0, 10.0, "Lisbon"),
            photo(4, 41.15, -8.63, "Porto", "PT"),
            photo(5, 46.95, 7.45, "Bern", "CH"),
            photo(6, 47.37, 8.54, "Zürich", "CH"),
            photo(7, 47.06, 8.31, "Lake Zürich shore", "CH"),
            photo(8, 52.52, 13.40, "Berlin", "DE"),
            photo(9, 52.52, 13.41, "Berlin", "DE"),
            photo(10, 1.0, 1.0, null),
            photo(11, 0.0, 0.0, "Null Island"),
        ),
    )

    @Test
    fun placesHaveTheMedianPositionTheMostFrequentCountryAndTheirCount() {
        val lisbon = places.single { it.name == "Lisbon" }
        assertEquals(GeoCoordinate(38.72, -9.13), lisbon.coordinate)
        assertEquals("PT", lisbon.countryCode)
        assertEquals(3, lisbon.count)
        // Photos without a place or at 0, 0 make no place.
        assertTrue(places.none { it.name == "Null Island" })
        assertEquals(6, places.size)
    }

    @Test
    fun prefixesComeFirstThenWordsThenInsideMostPhotosFirst() {
        assertEquals(listOf("Berlin", "Bern"), KnownPlaces.search("ber", places).map { it.name })
        // Case and diacritics are ignored; a word inside the name comes after the name's start.
        assertEquals(listOf("Zürich", "Lake Zürich shore"), KnownPlaces.search("zuri", places).map { it.name })
        assertEquals(listOf("Porto"), KnownPlaces.search("ort", places).map { it.name })
        assertEquals(emptyList<KnownPlace>(), KnownPlaces.search("  ", places))
        assertEquals(emptyList<KnownPlace>(), KnownPlaces.search("Madrid", places))
        assertEquals(1, KnownPlaces.search("r", places, limit = 1).size)
    }
}
