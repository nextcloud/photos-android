/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.map.NextcloudMap
import com.nextcloud.android.common.ui.map.rememberNextcloudMapState
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.spatialk.geojson.Position
import kotlin.math.abs

/** A position in decimal degrees. */
data class LatLng(val latitude: Double, val longitude: Double)

/**
 * The map of the place tab (SPEC §7.16): opens at [start] (zoomed in) or the whole world, shows [dots] where the photos
 * are now and [chosen] as the place picked so far, and reports the position under its centre to [onCenter] while it
 * moves. The app uses [MapLibreLocationPicker] (android-common's map); tests draw a plain surface.
 */
fun interface LocationPickerMap {
    @Composable
    fun Map(modifier: Modifier, start: LatLng?, dots: List<LatLng>, chosen: LatLng?, onCenter: (LatLng) -> Unit)
}

/** The real map, or [LocationPickerTesting.map] in end-to-end tests. */
val MapLibreLocationPicker = LocationPickerMap { modifier, start, dots, chosen, onCenter ->
    val replacement = LocationPickerTesting.map
    if (replacement != null) {
        replacement.Map(modifier, start, dots, chosen, onCenter)
    } else {
        MapLibreMap(modifier, start, dots, chosen, onCenter)
    }
}

@Composable
private fun MapLibreMap(
    modifier: Modifier,
    start: LatLng?,
    dots: List<LatLng>,
    chosen: LatLng?,
    onCenter: (LatLng) -> Unit,
) {
    val initial = start?.let { CameraPosition(center = Position(it.longitude, it.latitude), zoom = PLACE_ZOOM) }
        ?: CameraPosition(center = Position(0.0, WORLD_LATITUDE), zoom = WORLD_ZOOM)
    val state = rememberNextcloudMapState(initial)
    val report by rememberUpdatedState(onCenter)
    LaunchedEffect(state) {
        snapshotFlow { state.cameraPosition.center }.collect { report(LatLng(it.latitude, it.longitude)) }
    }
    // A place chosen elsewhere (found by name, typed coordinates) brings the map there; "Use this place" is there.
    LaunchedEffect(state, chosen) {
        val target = chosen ?: return@LaunchedEffect
        val center = state.cameraPosition.center
        if (abs(center.latitude - target.latitude) > SAME_PLACE ||
            abs(center.longitude - target.longitude) > SAME_PLACE
        ) {
            state.animateCamera(
                CameraUpdate(
                    center = Position(target.longitude, target.latitude),
                    zoom = maxOf(state.cameraPosition.zoom, PLACE_ZOOM),
                ),
            )
        }
    }
    Box(modifier) {
        NextcloudMap(state = state, modifier = Modifier.fillMaxSize()) {
            dots.take(MAX_DOTS).forEachIndexed { index, dot ->
                key(index) {
                    Dot(Modifier.placedAt(Position(dot.longitude, dot.latitude)), MaterialTheme.colorScheme.outline)
                }
            }
            chosen?.let {
                Dot(
                    Modifier.placedAt(Position(it.longitude, it.latitude)),
                    MaterialTheme.colorScheme.primary,
                    CHOSEN_SIZE,
                )
            }
        }
        CenterPin(Modifier.align(Alignment.Center))
    }
}

/** The pin in the middle of the map: the place "Use this place" takes. */
@Composable
internal fun CenterPin(modifier: Modifier) {
    Icon(
        Icons.Outlined.Add,
        contentDescription = stringResource(R.string.organize_pin),
        tint = MaterialTheme.colorScheme.primary,
        modifier = modifier.size(PIN_SIZE),
    )
}

@Composable
internal fun Dot(modifier: Modifier, color: Color, size: Dp = DOT_SIZE) {
    Box(
        modifier
            .size(size)
            .background(color, CircleShape)
            .border(1.dp, Color.White, CircleShape),
    )
}

/** A stand-in map for tests: a plain surface whose centre is [center]. */
class FixedLocationPicker(private val center: LatLng) : LocationPickerMap {
    @Composable
    override fun Map(
        modifier: Modifier,
        start: LatLng?,
        dots: List<LatLng>,
        chosen: LatLng?,
        onCenter: (LatLng) -> Unit,
    ) {
        LaunchedEffect(Unit) { onCenter(center) }
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
            chosen?.let { Dot(Modifier.align(Alignment.Center), MaterialTheme.colorScheme.primary, CHOSEN_SIZE) }
            CenterPin(Modifier.align(Alignment.Center))
        }
    }
}

/**
 * End-to-end tests on the emulator swap the MapLibre map for a plain [map]: CI loads no tiles, and MapLibre's effects
 * do not run under the Compose test rule's dispatcher.
 */
object LocationPickerTesting {
    @VisibleForTesting
    @Volatile
    var map: LocationPickerMap? = null
}

private const val PLACE_ZOOM = 10.0
private const val WORLD_ZOOM = 1.0
private const val WORLD_LATITUDE = 30.0
private const val MAX_DOTS = 200
private const val SAME_PLACE = 1e-6
private val DOT_SIZE = 8.dp
private val CHOSEN_SIZE = 16.dp
private val PIN_SIZE = 36.dp
