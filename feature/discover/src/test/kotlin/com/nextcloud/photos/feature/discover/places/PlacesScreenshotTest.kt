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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.places.PlaceSource
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.map.MapPoint
import com.nextcloud.photos.core.domain.map.MapTimeline
import com.nextcloud.photos.core.domain.map.PhotoCluster
import com.nextcloud.photos.core.domain.map.PhotoClusterIndex
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Places (SPEC §7.8): the places grid and the map with clustered markers over a fake map (no MapLibre on the JVM). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PlacesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val covers = PlaceCovers { fileId, _, _, modifier ->
        val color = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
    }

    private val places = listOf(
        Place("Lisbon", 212, cover = 1, countryCode = "PT"),
        Place("Porto", 31, cover = 2, countryCode = "PT"),
        Place("Berlin", 58, cover = 3, countryCode = "DE"),
        Place("Kyoto", 12, cover = 4, countryCode = "JP"),
        Place("Somewhere", 3, cover = null, countryCode = null),
    )

    private fun content(darkTheme: Boolean, body: @Composable () -> Unit) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { body() } } }
    }

    private fun list(darkTheme: Boolean, grouped: Boolean = true) = content(darkTheme) {
        val shown = if (grouped) places else places.map { it.copy(countryCode = null) }
        PlacesScreen(
            state = PlacesUiState(
                loaded = true,
                groups = Places.grouped(shown, Locale.ENGLISH),
                source = PlaceSource.SERVER,
                serverPlaces = true,
            ),
            covers = covers,
            onOpen = {},
            onRefresh = {},
            title = { PlacesModeSwitch(PlacesMode.GRID, onMode = {}) },
            onBack = {},
        )
    }

    @Test
    fun placesByCountry() {
        list(darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun placesByCountryDark() {
        list(darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun placesWithoutCountriesByCount() {
        list(darkTheme = false, grouped = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun noPlacesYet() {
        content(darkTheme = false) {
            PlacesScreen(PlacesUiState(loaded = true), covers, onOpen = {}, onRefresh = {})
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun aPlaceOpens() {
        val opened = mutableListOf<String>()
        content(darkTheme = false) {
            PlacesScreen(
                PlacesUiState(loaded = true, groups = Places.grouped(places, Locale.ENGLISH)),
                covers,
                onOpen = { opened += it.name },
                onRefresh = {},
            )
        }
        compose.onNodeWithText("Porto").performClick()
        assertEquals(listOf("Porto"), opened)
        compose.onNodeWithText("Portugal").assertExists()
    }

    // The map: photos around Lisbon, Porto and Berlin over two years, clustered for a view of western Europe.
    private val zone = ZoneId.of("Europe/Lisbon")
    private val points = buildList {
        var id = 1L
        repeat(40) { add(MapPoint(id++, 38.72 + it * 0.001, -9.14 - it * 0.001, 1_700_000_000L + it * 86_400L)) }
        repeat(5) { add(MapPoint(id++, 41.15 + it * 0.001, -8.63, 1_690_000_000L + it * 86_400L)) }
        add(MapPoint(id++, 52.52, 13.40, 1_720_000_000L))
        repeat(3) { add(MapPoint(id++, 48.85, 2.35 + it * 0.002, 1_710_000_000L)) }
    }
    private val view = MapViewport(west = -14.0, south = 34.0, east = 18.0, north = 56.0, zoom = 5.0)

    private fun mapState(range: IntRange? = null): MapUiState {
        val timeline = MapTimeline.of(points.minOf { it.time }, points.maxOf { it.time }, zone)!!
        val period = range?.let { timeline.period(it.first, it.last) }
        val shown = points.filter { period == null || it.time in period }
        return MapUiState(
            loaded = true,
            photoCount = points.size,
            timeline = timeline,
            range = range,
            clusters = PhotoClusterIndex(shown).clusters(view.west, view.south, view.east, view.north, view.zoom),
            camera = MapCamera.Fit(view.west, view.south, view.east, view.north),
        )
    }

    private fun map(
        state: MapUiState,
        darkTheme: Boolean,
        timeRange: Boolean = false,
        onMarker: (PhotoCluster) -> Unit = {
        },
    ) = content(darkTheme) {
        PhotoMapScreen(
            state = state,
            surface = FakeMap(view),
            covers = covers,
            onViewport = {},
            onRange = { _, _ -> },
            onResetRange = {},
            onMarker = onMarker,
            onPhotosInArea = {},
            title = { PlacesModeSwitch(PlacesMode.MAP, onMode = {}) },
            onBack = {},
            initialTimeRange = timeRange,
        )
    }

    @Test
    fun mapWithClusteredMarkers() {
        map(mapState(), darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun mapWithClusteredMarkersDark() {
        map(mapState(), darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun mapWithTimeRange() {
        map(mapState(range = 4..9), darkTheme = false, timeRange = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun mapWithoutGeotaggedPhotos() {
        map(MapUiState(loaded = true), darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun aMarkerOpensItsPhotos() {
        val opened = mutableListOf<Int>()
        map(mapState(), darkTheme = false, onMarker = { opened += it.count })
        compose.onNodeWithContentDescription("40 photos").performClick()
        assertEquals(listOf(40), opened)
        compose.onNodeWithContentDescription("1 photo").assertExists()
    }
}

/**
 * A fake map for the screenshots, as MapLibre's renderer does not run on the JVM: a plain "tile" pattern with a
 * coastline-like shape, and the markers placed by an equirectangular projection of [view].
 */
private class FakeMap(private val view: MapViewport) : PhotoMapSurface {
    @Composable
    override fun Map(
        modifier: Modifier,
        camera: MapCamera,
        clusters: List<PhotoCluster>,
        contentPadding: PaddingValues,
        onViewport: (MapViewport) -> Unit,
        marker: @Composable (PhotoCluster, Modifier) -> Unit,
    ) {
        LaunchedEffect(Unit) { onViewport(view) }
        BoxWithConstraints(modifier.background(Color(0xFFAAD3DF))) {
            val width = constraints.maxWidth.toFloat()
            val height = constraints.maxHeight.toFloat()
            Canvas(Modifier.fillMaxSize()) {
                // Land east of a coastline, and a grid of tiles.
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.18f, 0f)
                    lineTo(size.width * 0.12f, size.height * 0.45f)
                    lineTo(size.width * 0.2f, size.height * 0.8f)
                    lineTo(size.width * 0.35f, size.height)
                    lineTo(size.width, size.height)
                    lineTo(size.width, 0f)
                    close()
                }
                drawPath(path, Color(0xFFF2EFE9))
                val step = size.width / TILES
                var x = 0f
                while (x < size.width) {
                    drawLine(Color(0x22000000), Offset(x, 0f), Offset(x, size.height))
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(Color(0x22000000), Offset(0f, y), Offset(size.width, y))
                    y += step
                }
            }
            clusters.forEach { cluster ->
                val px = ((cluster.longitude - view.west) / (view.east - view.west) * width).roundToInt()
                val py = ((view.north - cluster.latitude) / (view.north - view.south) * height).roundToInt()
                marker(
                    cluster,
                    Modifier.layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints())
                        layout(placeable.width, placeable.height) {
                            placeable.place(px - placeable.width / 2, py - placeable.height / 2)
                        }
                    },
                )
            }
            Text(
                "© OpenStreetMap contributors (fake map)",
                Modifier.offset {
                    IntOffset(8, (height - 48).roundToInt())
                },
            )
        }
    }

    private companion object {
        const val TILES = 4
    }
}
