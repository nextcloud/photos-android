/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.map.NextcloudMap
import com.nextcloud.android.common.ui.map.rememberNextcloudMapState
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.map.StyleLoadState
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position

/** A line of the travel map: points along a great circle, its width (dp) and colour. */
data class TravelLine(val points: List<GeoCoordinate>, val width: Float, val color: Color)

/** A place on the travel map: drawn by the screen at its coordinate. */
data class TravelMarker(val key: String, val coordinate: GeoCoordinate)

/**
 * The map under the travel lines and markers (TG-2). The app uses [MapLibreTravelMap]; tests draw a fake map, as
 * MapLibre's renderer does not run on the JVM.
 */
fun interface TravelMapSurface {
    /** Draws the world map, [lines] over it, [marker] at each of [markers]; fits the camera to [focus] when given. */
    @Composable
    @Suppress("LongParameterList")
    fun Map(
        modifier: Modifier,
        lines: List<TravelLine>,
        markers: List<TravelMarker>,
        focus: List<GeoCoordinate>?,
        contentPadding: PaddingValues,
        marker: @Composable (TravelMarker, Modifier) -> Unit,
    )
}

/** The real travel map: android-common's MapLibre map (flat: MapLibre Native draws no globe), lines projected on it. */
val MapLibreTravelMap = TravelMapSurface { modifier, lines, markers, focus, contentPadding, marker ->
    // A style that fails to load shows as such, with a retry (as the photo map).
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    key(attempt) {
        val state = rememberNextcloudMapState(CameraPosition(center = Position(0.0, WORLD_LATITUDE), zoom = 1.0))
        LaunchedEffect(state, focus) {
            val points = focus?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
            val box = BoundingBox(
                points.minOf { it.longitude },
                points.minOf { it.latitude },
                points.maxOf { it.longitude },
                points.maxOf { it.latitude },
            )
            state.animateCameraToBounds(box, CameraFit(fitPadding = DpPadding(PADDING, PADDING, PADDING, PADDING)))
        }
        MapOrFailure(
            failed = state.style.loadState is StyleLoadState.Failed,
            onRetry = { attempt++ },
            modifier = modifier,
        ) {
            NextcloudMap(state = state, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
                Canvas(Modifier.fillMaxSize()) {
                    // Read so the lines follow every camera move.
                    state.cameraPosition
                    for (line in lines) {
                        val path = Path()
                        var started = false
                        for (point in line.points) {
                            // Null while the map is not laid out yet.
                            val offset = state.screenLocationFromPosition(Position(point.longitude, point.latitude))
                                ?: continue
                            val at = Offset(offset.x.toPx(), offset.y.toPx())
                            if (started) path.lineTo(at.x, at.y) else path.moveTo(at.x, at.y)
                            started = true
                        }
                        drawPath(path, line.color, style = Stroke(width = line.width.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                markers.forEach { place ->
                    key(place.key) {
                        marker(
                            place,
                            Modifier.placedAt(Position(place.coordinate.longitude, place.coordinate.latitude)),
                        )
                    }
                }
            }
        }
    }
}

private const val WORLD_LATITUDE = 30.0
private val PADDING = 48.dp
