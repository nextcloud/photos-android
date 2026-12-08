/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.map.NextcloudMap
import com.nextcloud.android.common.ui.map.rememberNextcloudMapState
import com.nextcloud.photos.core.domain.map.PhotoCluster
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position

/**
 * The map under the markers (MP-1). The app uses [MapLibrePhotoMap] (android-common's map with OpenFreeMap tiles);
 * tests draw a fake map, as MapLibre's renderer does not run on the JVM.
 */
fun interface PhotoMapSurface {
    /**
     * Draws the map opening at [camera], reports what it shows to [onViewport] after each move and draws [marker] for
     * each of [clusters] at its place.
     */
    @Composable
    fun Map(
        modifier: Modifier,
        camera: MapCamera,
        clusters: List<PhotoCluster>,
        contentPadding: PaddingValues,
        onViewport: (MapViewport) -> Unit,
        marker: @Composable (PhotoCluster, Modifier) -> Unit,
    )
}

/** The real map: android-common's MapLibre map, markers as Compose UI placed on it. */
val MapLibrePhotoMap = PhotoMapSurface { modifier, camera, clusters, contentPadding, onViewport, marker ->
    val replacement = PhotoMapTesting.surface
    if (replacement != null) {
        replacement.Map(modifier, camera, clusters, contentPadding, onViewport, marker)
    } else {
        MapLibreMap(modifier, camera, clusters, contentPadding, onViewport, marker)
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun MapLibreMap(
    modifier: Modifier,
    camera: MapCamera,
    clusters: List<PhotoCluster>,
    contentPadding: PaddingValues,
    onViewport: (MapViewport) -> Unit,
    marker: @Composable (PhotoCluster, Modifier) -> Unit,
) {
    val initial = (camera as? MapCamera.Center)?.let {
        CameraPosition(center = Position(it.longitude, it.latitude), zoom = it.zoom)
    } ?: CameraPosition(center = Position(0.0, WORLD_LATITUDE), zoom = 1.0)
    val state = rememberNextcloudMapState(initial)
    val report by rememberUpdatedState(onViewport)
    // Around all photos once; the camera then stays where the user moves it (also across rotation).
    var fitted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state, camera) {
        when (camera) {
            is MapCamera.Fit -> if (!fitted) {
                state.fitCameraToBounds(
                    BoundingBox(camera.west, camera.south, camera.east, camera.north),
                    CameraFit(fitPadding = DpPadding(FIT_PADDING, FIT_PADDING, FIT_PADDING, FIT_PADDING)),
                )
                fitted = true
            }

            is MapCamera.Center -> Unit
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.cameraPosition }
            .debounce(CAMERA_DEBOUNCE_MS)
            .collect { position ->
                val bounds = state.getVisibleBounds() ?: return@collect
                report(MapViewport(bounds.west, bounds.south, bounds.east, bounds.north, position.zoom))
            }
    }
    NextcloudMap(state = state, modifier = modifier, contentPadding = contentPadding) {
        clusters.forEach { cluster ->
            key(cluster.key, cluster.longitude) {
                marker(cluster, Modifier.placedAt(Position(cluster.longitude, cluster.latitude)))
            }
        }
    }
}

/**
 * End-to-end tests on the emulator swap the MapLibre map for a plain [surface]: CI loads no tiles, and MapLibre's
 * effects do not run under the Compose test rule's dispatcher.
 */
object PhotoMapTesting {
    @VisibleForTesting
    @Volatile
    var surface: PhotoMapSurface? = null
}

private const val CAMERA_DEBOUNCE_MS = 80L
private val FIT_PADDING = 48.dp
private const val WORLD_LATITUDE = 30.0
