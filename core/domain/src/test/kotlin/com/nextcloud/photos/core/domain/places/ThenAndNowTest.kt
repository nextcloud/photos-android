/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Geo helpers, "Then and now" and the time-lapse plan (as iOS `PlacesDelightTests`). */
class ThenAndNowTest {
    private val utc = ZoneOffset.UTC

    private fun date(year: Int, month: Int = 6, day: Int = 1, hour: Int = 12) =
        LocalDateTime.of(year, month, day, hour, 0).toEpochSecond(utc)

    @Suppress("LongParameterList")
    private fun item(
        id: Long,
        latitude: Double,
        longitude: Double,
        time: Long,
        place: String? = null,
        country: String? = null,
        favorite: Boolean = false,
    ) = LocatedItem(id, time, GeoCoordinate(latitude, longitude), place, country, favorite)

    /** Metres north of a coordinate, in degrees of latitude. */
    private fun north(metres: Double) = metres / 111_195

    @Test
    fun distancesAreGreatCircles() {
        val lisbon = GeoCoordinate(38.7223, -9.1393)
        val berlin = GeoCoordinate(52.52, 13.405)
        assertTrue(abs(lisbon.distance(berlin) - 2_312_000) < 10_000)
        assertEquals(0.0, lisbon.distance(lisbon), 0.0)
        // Across the antimeridian: two points 0.2° apart, not 359.8°.
        assertTrue(abs(GeoCoordinate(0.0, 179.9).distance(GeoCoordinate(0.0, -179.9)) - 22_239) < 50)
        assertFalse(GeoCoordinate(0.0, 0.0).isValid)
        assertFalse(GeoCoordinate(91.0, 0.0).isValid)
        assertTrue(GeoCoordinate(-33.9, 151.2).isValid)
    }

    @Test
    fun centroidWrapsAroundTheAntimeridian() {
        val value = GeoCentroid().apply {
            add(GeoCoordinate(10.0, 179.0))
            add(GeoCoordinate(20.0, -179.0))
        }.value!!
        assertEquals(15.0, value.latitude, 1e-9)
        assertEquals(180.0, abs(value.longitude), 1e-9)
    }

    @Test
    @Suppress("NestedBlockDepth")
    fun gridFindsEverythingWithinItsRadius() {
        for (latitude in listOf(0.0, 45.0, 70.0, 85.0, 89.95, -60.0)) {
            for (longitude in listOf(0.0, 179.9995, -179.9995)) {
                val center = GeoCoordinate(latitude, longitude)
                val grid = GeoGrid<Int>(100.0)
                val expected = mutableSetOf<Int>()
                for (index in 0 until 36) {
                    val angle = Math.toRadians(index * 10.0)
                    val latitudeOffset = 99.0 * cos(angle) / 111_195
                    val longitudeOffset = 99.0 * sin(angle) / (111_195 * max(cos(Math.toRadians(latitude)), 1e-6))
                    var pointLongitude = longitude + longitudeOffset
                    if (pointLongitude >
                        180
                    ) {
                        pointLongitude -= 360
                    } else if (pointLongitude < -180) {
                        pointLongitude += 360
                    }
                    val point = GeoCoordinate(minOf(90.0, latitude + latitudeOffset), pointLongitude)
                    if (point.distance(center) > 100) continue
                    grid.insert(index, point)
                    expected += index
                }
                assertTrue("at $latitude, $longitude", grid.candidates(center).toSet().containsAll(expected))
            }
        }
    }

    @Test
    fun spotsNeedTwoYearsWithin100Metres() {
        val items = listOf(
            // Lisbon viewpoint: 2014, 2019, 2025, within a few metres.
            item(1, 38.7139, -9.1334, date(2014), "Lisbon", "PT"),
            item(2, 38.7139 + north(30.0), -9.1334, date(2019), "Lisbon", "PT"),
            item(3, 38.7139 - north(40.0), -9.1334, date(2025), "Lisbon", "pt", favorite = true),
            item(4, 38.7139 + north(10.0), -9.1334, date(2025, 7), "Lisbon", "PT"),
            // 300 m away: not the same spot, and only one year.
            item(5, 38.7139 + north(300.0), -9.1334, date(2016), "Lisbon"),
            // Berlin, two photos of the same year: no spot.
            item(6, 52.52, 13.405, date(2020)),
            item(7, 52.52, 13.405, date(2020, 8)),
            // Rome: two years.
            item(8, 41.8902, 12.4922, date(2011), "Rome"),
            item(9, 41.8902, 12.4923, date(2022), "Rome"),
        )
        val spots = ThenAndNow.spots(items.shuffled(), utc)
        assertEquals(2, spots.size)
        val lisbon = spots[0]
        assertEquals("Lisbon", lisbon.placeName)
        assertEquals("PT", lisbon.countryCode)
        assertEquals(listOf(2014, 2019, 2025), lisbon.years.map { it.year })
        assertEquals("the favourite leads its year", listOf(3L, 4L), lisbon.years[2].items)
        assertEquals(listOf(1L, 2L, 3L), lisbon.covers)
        assertEquals("Lisbon · 2014 · 2019 · 2025", ThenAndNow.title(lisbon, "?"))
        assertEquals("Rome", spots[1].placeName)
        assertEquals(listOf(2011, 2022), spots[1].years.map { it.year })
    }

    @Test
    fun theAreaOfASpotHoldsItsPhotos() {
        val spot = ThenAndNowSpot(
            "s",
            GeoCoordinate(38.7139, -9.1334),
            null,
            null,
            listOf(ThenAndNowSpot.Year(2014, listOf(1)), ThenAndNowSpot.Year(2019, listOf(2))),
        )
        val all = ThenAndNow.area(spot, zone = utc)
        assertTrue(all.contains(38.7139 + north(150.0), -9.1334, date(2030)))
        assertFalse(all.contains(38.7139 + north(250.0), -9.1334, date(2030)))
        val year = ThenAndNow.area(spot, 2019, utc)
        assertTrue(year.contains(38.7139, -9.1334, date(2019)))
        assertFalse(year.contains(38.7139, -9.1334, date(2020, 1, 1, 0)))
        val dateLine = spot.copy(center = GeoCoordinate(-17.0, 179.9999))
        assertTrue(ThenAndNow.area(dateLine).contains(-17.0, -179.9999, 0))
    }

    /** The viewer's search box holds every photo within the radius, also near the poles and across the antimeridian. */
    @Test
    fun searchBoxHoldsTheRadius() {
        val box = ThenAndNow.searchBox(GeoCoordinate(38.7139, -9.1334))
        assertTrue(box.contains(38.7139 + north(95.0), -9.1334, 0))
        assertFalse(box.contains(38.7139 + north(150.0), -9.1334, 0))
        val near = GeoCoordinate(89.9995, 10.0)
        val polar = ThenAndNow.searchBox(near)
        assertTrue(polar.contains(89.9995, 10.0, 0))
        assertTrue(polar.north <= GeoCoordinate.MAX_LATITUDE)
        val dateLine = ThenAndNow.searchBox(GeoCoordinate(-17.0, 179.9999))
        assertTrue(dateLine.west > dateLine.east)
        assertTrue(dateLine.contains(-17.0, -179.9999, 0))
    }

    @Test
    fun aroundIdsNameTheirPhoto() {
        assertEquals(42L, ThenAndNow.anchorOf(ThenAndNow.aroundId(42)))
        assertNull(ThenAndNow.anchorOf("spot-42"))
        assertNull(ThenAndNow.anchorOf("around-x"))
    }

    @Test
    fun titlesShortenLongYearLists() {
        val years = (2010..2016).map { ThenAndNowSpot.Year(it, listOf(it.toLong())) }
        val spot = ThenAndNowSpot("s", GeoCoordinate(1.0, 1.0), null, null, years)
        assertEquals("Here · 2010 · 2011 · 2012 · … · 2016", ThenAndNow.title(spot, "Here"))
    }

    @Test
    fun viewerSpotIsCentredOnThePhoto() {
        val photo = item(10, 48.8584, 2.2945, date(2024), "Paris")
        val nearby = listOf(
            item(11, 48.8584 + north(80.0), 2.2945, date(2012), "Paris"),
            item(12, 48.8584 + north(150.0), 2.2945, date(2015), "Paris"),
            item(13, 48.8584 - north(20.0), 2.2945, date(2024, 9), "Paris", favorite = true),
        )
        val spot = ThenAndNow.spotAround(photo, nearby + photo, utc)!!
        assertEquals(listOf(2012, 2024), spot.years.map { it.year })
        assertEquals("the photo itself leads its year, before the favourite", listOf(10L, 13L), spot.years[1].items)
        assertNull(ThenAndNow.spotAround(photo, listOf(nearby[1]), utc))
    }

    @Test
    fun distinctPlacesKeepOneSpotPerName() {
        fun spot(id: String, name: String?) = ThenAndNowSpot(
            id,
            GeoCoordinate(1.0, 1.0),
            name,
            null,
            listOf(ThenAndNowSpot.Year(2000, listOf(1)), ThenAndNowSpot.Year(2001, listOf(2))),
        )
        val result = ThenAndNow.distinctPlaces(
            listOf(spot("a", "Lisbon"), spot("b", "Lisbon"), spot("c", null), spot("d", null), spot("e", "Rome")),
            limit = 3,
        )
        assertEquals(listOf("a", "c", "d"), result.map { it.id })
    }

    @Test
    fun comparedPhotosAreSpreadOverTheYear() {
        val compared = ThenAndNow.compared(ThenAndNowSpot.Year(2020, (1L..100L).toList()), limit = 6)
        assertEquals(6, compared.size)
        assertEquals(listOf(1L, 2L, 3L), compared.take(3))
        assertEquals(6, compared.toSet().size)
        assertTrue(compared.last() > 60)
        assertEquals(listOf(5L, 6L), ThenAndNow.compared(ThenAndNowSpot.Year(2020, listOf(5, 6)), limit = 6))
    }

    @Test
    fun alignedYearsLeadWithTheMatchingView() {
        val spot = ThenAndNowSpot(
            "s",
            GeoCoordinate(1.0, 1.0),
            "X",
            null,
            listOf(
                ThenAndNowSpot.Year(2015, listOf(11, 12, 13)),
                ThenAndNowSpot.Year(2020, listOf(21, 22, 23, 29)),
                ThenAndNowSpot.Year(2025, listOf(31, 33)),
            ),
        )
        fun view(id: Long) = (id % 10).toDouble()
        val aligned = ThenAndNow.alignedYears(spot) { a, b -> abs(view(a) - view(b)) }
        assertEquals(listOf(11L, 21L, 31L), aligned.covers)
        val anchored = ThenAndNow.alignedYears(spot, anchorYear = 2020, anchorCandidates = 1) { a, b ->
            abs(view(a) - view(b))
        }
        assertEquals(listOf(11L, 21L, 31L), anchored.covers)
        val match = setOf(33L, 13L, 23L)
        val shifted = ThenAndNow.alignedYears(spot) { a, b -> if (a in match && b in match) 0.0 else 5.0 }
        assertEquals(listOf(13L, 23L, 33L), shifted.covers)
        assertEquals(listOf(33L, 31L), shifted.years[2].items)
        assertEquals(spot, ThenAndNow.alignedYears(spot) { _, _ -> null })
    }

    @Test
    fun timeLapseHoldsFadesAndStops() {
        val plan = TimeLapsePlan(count = 3, hold = 2.0, fade = 1.0, zoom = 1.1)
        assertEquals(8.0, plan.duration, 0.0)
        val start = plan.moment(0.0)
        assertTrue(start.from == 0 && start.to == 1 && start.mix == 0.0)
        val fading = plan.moment(2.5)
        assertTrue(fading.from == 0 && fading.to == 1 && abs(fading.mix - 0.5) < 1e-9)
        assertEquals(0, plan.moment(2.4).captioned)
        assertEquals(1, plan.moment(2.6).captioned)
        val second = plan.moment(3.5)
        assertTrue(second.from == 1 && second.mix == 0.0)
        val end = plan.moment(100.0)
        assertTrue("the last photo is held", end.from == 2 && end.mix == 0.0)
        assertTrue(abs(plan.moment(2.999).toScale - plan.moment(3.0).fromScale) < 0.01)
        assertTrue(plan.moment(1.0).fromScale > 1 && plan.moment(1.0).fromScale <= 1.1)
        assertEquals(80, plan.frameTimes(10).size)
    }

    @Test
    fun playerLoopsAndRespectsReducedMotion() {
        val plan = TimeLapsePlan.player(count = 2, reduceMotion = true)
        assertEquals(1.0, plan.zoom, 0.0)
        assertTrue(plan.loops)
        val wrap = plan.moment(plan.segment + plan.hold + plan.fade / 2)
        assertTrue(wrap.from == 1 && wrap.to == 0 && wrap.mix > 0.4)
        assertEquals(0, plan.moment(plan.duration + 0.1).from)
        assertEquals(0.0, TimeLapsePlan(count = 0).moment(3.0).mix, 0.0)
    }
}
