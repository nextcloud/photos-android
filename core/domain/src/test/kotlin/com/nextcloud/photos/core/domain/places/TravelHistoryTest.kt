/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs

/** The travel history (TG-1, as iOS `PlacesDelightTests`' travel cases). */
class TravelHistoryTest {
    private val utc = ZoneOffset.UTC

    private fun date(year: Int, month: Int = 6, day: Int = 1) =
        LocalDateTime.of(year, month, day, 12, 0).toEpochSecond(utc)

    private fun item(
        id: Long,
        latitude: Double,
        longitude: Double,
        time: Long,
        place: String? = null,
        country: String? = null,
    ) = LocatedItem(id, time, GeoCoordinate(latitude, longitude), place, country)

    /** Home in Berlin, a trip to Lisbon and Porto in 2019, Rome in 2023, a day trip to Potsdam. */
    private val library: List<LocatedItem> = buildList {
        var id = 1L
        fun add(latitude: Double, longitude: Double, time: Long, place: String?, country: String?) {
            add(item(id++, latitude, longitude, time, place, country))
        }
        for (day in 1..28 step 3) add(52.52, 13.405, date(2019, 3, day), "Berlin", "DE")
        add(38.7223, -9.1393, date(2019, 5, 1), "Lisbon", "PT")
        add(38.7223, -9.1393, date(2019, 5, 2), "Lisbon", "PT")
        add(41.1579, -8.6291, date(2019, 5, 4), "Porto", "PT")
        for (day in 1..28 step 4) add(52.52, 13.405, date(2019, 9, day), "Berlin", "DE")
        add(52.39, 13.065, date(2020, 7, 1), "Potsdam", "DE") // 27 km: still home
        add(41.9028, 12.4964, date(2023, 4, 1), "Rome", null) // no country on the server
        add(41.9028, 12.4964, date(2023, 4, 2), "Rome", null)
        for (day in 1..5) add(52.52, 13.405, date(2023, 10, day * 5), "Berlin", "DE")
    }

    @Test
    fun historyFindsHomeTripsAndPlaces() {
        val history = TravelHistory.of(library.shuffled(), utc)
        val home = history.home!!
        assertEquals("Berlin", history.places[home].name)
        assertEquals(
            setOf("Berlin", "Lisbon", "Porto", "Potsdam", "Rome"),
            history.places.mapNotNull {
                it.name
            }.toSet(),
        )
        assertEquals("Potsdam is near home: not a trip", 2, history.trips.size)
        val portugal = history.trips[0]
        assertEquals(listOf("Lisbon", "Porto"), portugal.placeNames)
        assertEquals(4, portugal.path.size)
        val expected = listOf(
            GeoCoordinate(52.52, 13.405),
            GeoCoordinate(38.7223, -9.1393),
            GeoCoordinate(41.1579, -8.6291),
            GeoCoordinate(52.52, 13.405),
        )
        val length = expected.zipWithNext { a, b -> a.distance(b) }.sum()
        assertTrue(abs(portugal.distance - length) < 100)
        assertEquals(listOf("Rome"), history.trips[1].placeNames)
        assertEquals(listOf(2023, 2020, 2019), history.years)
    }

    @Test
    fun statsAndCountriesPerYear() {
        var history = TravelHistory.of(library, utc)
        val all = history.stats()
        assertEquals("Rome has no country yet", 2, all.countries)
        assertEquals(2, all.trips)
        assertEquals(5, all.places)
        assertEquals(library.size, all.items)
        assertEquals("Lisbon", history.places[all.farthest!!.place].name)

        val rome = history.placesWithoutCountry.first()
        assertEquals("Rome", rome.name)
        history = history.assigningCountries(mapOf(rome.id to "it"))
        assertTrue(history.placesWithoutCountry.isEmpty())
        val countries = history.countries()
        assertEquals(listOf("DE", "PT", "IT"), countries.map { it.code })
        assertEquals(listOf(2019, 2020, 2023), countries[0].years)
        assertEquals(2, countries[1].places.size)
        assertEquals(2, history.itemsInCountry("IT").size)

        val year2019 = history.stats(2019)
        assertEquals(2, year2019.countries)
        assertEquals(1, year2019.trips)
        assertEquals(history.trips[0].distance, year2019.distance, 0.0)
        assertEquals(2, history.stats(2023).countries)
        assertEquals(listOf("DE"), history.countries(2020).map { it.code })
        assertEquals("Berlin", history.places(2023).first().name)
        assertEquals(0, history.stats(2021).items)
    }

    @Test
    fun legsAreDrawnOncePerPairOfPlaces() {
        val items = library.filter { it.place == "Berlin" } + listOf(
            item(900, 38.7223, -9.1393, date(2024, 2, 1), "Lisbon"),
            item(901, 52.52, 13.405, date(2024, 3, 1), "Berlin"),
            item(902, 38.7223, -9.1393, date(2025, 2, 1), "Lisbon"),
            item(903, 41.1579, -8.6291, date(2025, 2, 3), "Porto"),
            item(904, 52.52, 13.405, date(2025, 3, 1), "Berlin"),
            item(905, 38.7223, -9.1393, date(2026, 2, 1), "Lisbon"),
        )
        val history = TravelHistory.of(items, utc)
        assertEquals(3, history.trips.size)
        val legs = history.legs()
        assertEquals(3, legs.size)
        fun name(place: Int) = history.places[place].name
        val homeLisbon = legs.first { setOf(name(it.from), name(it.to)) == setOf("Berlin", "Lisbon") }
        assertEquals(3, homeLisbon.count)
        assertEquals(date(2026, 2, 1), homeLisbon.latest)
        assertEquals(homeLisbon.id, legs.last().id)
        assertEquals(3, history.legs(2025).size)
        assertEquals(listOf(1), history.legs(2024).map { it.count })
        assertEquals(listOf("Berlin", "Lisbon", "Porto", "Berlin"), history.trips[1].stops.map(::name))
    }

    @Test
    fun itemsOfPlacesAndTrips() {
        val history = TravelHistory.of(library, utc)
        val lisbon = history.places.first { it.name == "Lisbon" }
        assertEquals(2, history.itemsOfPlace(lisbon.id).size)
        assertEquals(3, history.itemsOfTrip(history.trips[0]).size)
        assertTrue(history.itemsOfPlace(999).isEmpty())
    }

    @Test
    fun tripsSplitOnLongGapsAndWithoutHome() {
        val items = listOf(
            item(1, 35.68, 139.69, date(2018, 1, 1)),
            item(2, 35.68, 139.69, date(2018, 1, 2)),
            item(3, 35.68, 139.69, date(2018, 1, 3)),
            item(4, -33.86, 151.2, date(2019, 2, 1)),
            item(5, -36.85, 174.76, date(2019, 2, 3)),
            item(6, -33.86, 151.2, date(2019, 6, 1)),
        )
        val history = TravelHistory.of(items, utc)
        assertEquals(35.68, history.places[history.home!!].coordinate.latitude, 1e-9)
        assertEquals(2, history.trips.size)
        assertEquals(2, history.trips[0].visits.size)
        assertEquals(0.0, TravelHistory.of(emptyList(), utc).stats().distance, 0.0)
        assertNull(TravelHistory.of(emptyList(), utc).home)
    }

    @Test
    fun flagsAndWorldShare() {
        assertEquals("🇵🇹", TravelHistory.flag("pt"))
        assertNull(TravelHistory.flag("PRT"))
        assertNull(TravelHistory.flag("1A"))
        assertEquals(0.2, TravelHistory.worldShare(39), 1e-12)
        assertEquals(1.0, TravelHistory.worldShare(400), 0.0)
    }
}
