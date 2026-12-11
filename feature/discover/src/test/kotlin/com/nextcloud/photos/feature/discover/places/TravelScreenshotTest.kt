/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.LocatedItem
import com.nextcloud.photos.core.domain.places.TravelHistory
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The travel map (SPEC §7.8, as iOS §15.6 TG-1…TG-3) over a fake map (no MapLibre on the JVM). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class TravelScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val covers = PlaceCovers { fileId, _, _, modifier ->
        val color = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
    }

    /** An equirectangular stand-in for the map: lines and markers where they are on the world. */
    private val fakeMap = TravelMapSurface { modifier, lines, markers, _, _, marker ->
        BoxWithConstraints(modifier.background(Color(0xFFB8D4E8))) {
            val width = maxWidth
            val height = maxHeight
            fun x(longitude: Double) = (longitude + 30) / 60
            fun y(latitude: Double) = (62 - latitude) / 30
            Canvas(Modifier.fillMaxSize()) {
                lines.forEach { line ->
                    val path = Path()
                    line.points.forEachIndexed { index, point ->
                        val at =
                            Offset(
                                (x(point.longitude) * size.width).toFloat(),
                                (y(point.latitude) * size.height).toFloat(),
                            )
                        if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
                    }
                    drawPath(path, line.color, style = Stroke(line.width.dp.toPx()))
                }
            }
            markers.forEach { place ->
                marker(
                    place,
                    Modifier.offset(
                        width * x(place.coordinate.longitude).toFloat() - 12.dp,
                        height * y(place.coordinate.latitude).toFloat() - 12.dp,
                    ),
                )
            }
        }
    }

    private fun date(year: Int, month: Int, day: Int) =
        LocalDateTime.of(year, month, day, 12, 0).toEpochSecond(ZoneOffset.UTC)

    private val history = TravelHistory.of(
        buildList {
            var id = 1L
            fun add(latitude: Double, longitude: Double, time: Long, place: String, country: String) {
                add(LocatedItem(id++, time, GeoCoordinate(latitude, longitude), place, country, isFavorite = false))
            }
            for (day in 1..28 step 3) add(52.52, 13.405, date(2019, 3, day), "Berlin", "DE")
            add(38.7223, -9.1393, date(2019, 5, 1), "Lisbon", "PT")
            add(41.1579, -8.6291, date(2019, 5, 4), "Porto", "PT")
            for (day in 1..28 step 4) add(52.52, 13.405, date(2019, 9, day), "Berlin", "DE")
            add(41.9028, 12.4964, date(2023, 4, 1), "Rome", "IT")
            add(41.9028, 12.4964, date(2023, 4, 2), "Rome", "IT")
            for (day in 1..5) add(52.52, 13.405, date(2023, 10, day * 5), "Berlin", "DE")
        },
        ZoneOffset.UTC,
    )
    private val state = TravelUiState(loaded = true, history = history)

    private fun content(darkTheme: Boolean = false, body: @Composable () -> Unit) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { body() } } }
    }

    @Test
    fun travel() {
        content { TravelScreen(state, fakeMap, covers, TravelActions(), onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun travelDarkWithATrip() {
        content(darkTheme = true) {
            TravelScreen(state.copy(trip = history.trips.first().id), fakeMap, covers, TravelActions(), onBack = {})
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun aYear() {
        content { TravelScreen(state.copy(year = 2023), fakeMap, covers, TravelActions(), onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun empty() {
        content { TravelScreen(TravelUiState(loaded = true), fakeMap, covers, TravelActions(), onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The visited countries by continent, Europe with three; a country opens its photos. */
    @Test
    fun countries() {
        val opened = mutableListOf<String>()
        content { CountriesScreen(state, onBack = {}, onOpenCountry = { opened += it }) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Europe · 3").assertExists()
        compose.onNodeWithText("Italy").performClick()
        assertEquals(listOf("IT"), opened)
    }

    /** Places without a country on the server: "Look up countries" and what it sends (as iOS). */
    @Test
    fun lookUpCountries() {
        var asked = 0
        val lookup = CountryLookupState(available = true, missing = 3)
        content { CountriesScreen(state.copy(lookup = lookup), onBack = {}, onLookUp = { asked++ }) }
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("lookup")
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Look up countries").performClick()
        assertEquals(1, asked)
    }

    /** No lookup where the device has no location service, nor when every place has a country. */
    @Test
    fun noLookupWithoutALocationService() {
        val lookup = CountryLookupState(available = false, missing = 3)
        content { CountriesScreen(state.copy(lookup = lookup), onBack = {}) }
        compose.onNodeWithText("Look up countries").assertDoesNotExist()
    }

    /** The scratch map: every flag by continent, the visited ones in colour. */
    @Test
    fun scratchMap() {
        content { CountriesScreen(state, onBack = {}) }
        compose.onNodeWithText("Scratch map").performClick()
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("scratch-Europe")
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("Germany").assertIsSelected()
        compose.onNodeWithContentDescription("France").assertIsNotSelected()
    }

    @Test
    @Config(qualifiers = "+night")
    fun scratchMapDark() {
        content(darkTheme = true) { CountriesScreen(state, onBack = {}) }
        compose.onNodeWithText("Scratch map").performClick()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun continentsAreCldrs() {
        assertEquals(CountryRegions.Continent.EUROPE, CountryRegions.continentOf("de"))
        assertEquals("019", CountryRegions.continentOf("BR")?.code)
        assertNull(CountryRegions.continentOf("ZZ"))
        val all = CountryRegions.Continent.entries.flatMap { it.countries }
        assertEquals(all.size, all.toSet().size)
        assertTrue("PT" in CountryRegions.countries(CountryRegions.Continent.EUROPE, Locale.ENGLISH))
        assertEquals("2014, 2019, 2025", yearList(listOf(2014, 2019, 2025)))
        assertEquals("2010–2016", yearList((2010..2016).toList()))
    }

    @Test
    fun card() {
        content { TravelCard(state, onOpen = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** A place opens its photos, a trip is picked and then opens its photos. */
    @Test
    fun placesAndTripsOpenTheirPhotos() {
        val areas = mutableListOf<MapArea>()
        val picked = mutableListOf<Int?>()
        content {
            TravelScreen(
                state.copy(trip = history.trips.first().id),
                fakeMap,
                covers,
                TravelActions(onPickTrip = { picked += it }, onOpenArea = { areas += it }),
                onBack = {},
            )
        }
        compose.onNodeWithContentDescription("Rome").performClick()
        compose.onNodeWithText("Photos").performClick()
        assertEquals(2, areas.size)
        assertTrue(areas[0].contains(41.9028, 12.4964, date(2023, 4, 1)))
        assertTrue(areas[1].contains(38.7223, -9.1393, date(2019, 5, 1)))
        compose.onNodeWithText("Rome").performClick()
        assertEquals(listOf<Int?>(history.trips[1].id), picked)
    }

    @Test
    fun greatCirclesAndStats() {
        val berlin = GeoCoordinate(52.52, 13.405)
        val lisbon = GeoCoordinate(38.7223, -9.1393)
        val points = berlin.greatCircle(lisbon, segments = 10)
        assertEquals(11, points.size)
        assertEquals(berlin.latitude, points.first().latitude, 1e-9)
        assertEquals(lisbon.longitude, points.last().longitude, 1e-9)
        // Across the antimeridian the longitudes stay continuous.
        val across = GeoCoordinate(0.0, 179.0).greatCircle(GeoCoordinate(0.0, -179.0), segments = 4)
        assertEquals(181.0, across.last().longitude, 1e-6)
        var line = ""
        content { line = travelStatsLine(history.stats(), Locale.US) }
        compose.waitForIdle()
        assertTrue(line, line.startsWith("3 countries · ") && line.endsWith(" mi"))
    }
}
