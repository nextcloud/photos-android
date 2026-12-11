/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.map.NextcloudMap
import com.nextcloud.android.common.ui.map.rememberNextcloudMapState
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position

/**
 * The map of the GPS track tab (SPEC §7.16, as iOS `TrackGeotagForm`): the [track] and where the [photos] land on it,
 * fitted around the track. The app uses [MapLibreTrackMap] (android-common's map); tests draw a plain surface.
 */
fun interface TrackMap {
    @Composable
    fun Map(modifier: Modifier, track: List<LatLng>, photos: List<LatLng>)
}

/** The real map, or [LocationPickerTesting]'s stand-in (a plain surface) in end-to-end tests. */
val MapLibreTrackMap = TrackMap { modifier, track, photos ->
    if (LocationPickerTesting.map != null) {
        PlainTrackMap.Map(modifier, track, photos)
    } else {
        MapLibreTrack(modifier, track, photos)
    }
}

/** A stand-in for tests: a plain surface. */
val PlainTrackMap = TrackMap { modifier, _, _ -> Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) }

@Composable
private fun MapLibreTrack(modifier: Modifier, track: List<LatLng>, photos: List<LatLng>) {
    val state = rememberNextcloudMapState(CameraPosition(center = Position(0.0, 0.0), zoom = 1.0))
    LaunchedEffect(state, track) {
        if (track.isEmpty()) return@LaunchedEffect
        state.fitCameraToBounds(
            BoundingBox(
                track.minOf { it.longitude },
                track.minOf { it.latitude },
                track.maxOf { it.longitude },
                track.maxOf { it.latitude },
            ),
            CameraFit(fitPadding = DpPadding(FIT_PADDING, FIT_PADDING, FIT_PADDING, FIT_PADDING)),
        )
    }
    // The track as dots (at most [MAX_TRACK_DOTS], evenly taken), the photos as larger dots over it.
    val step = (track.size / MAX_TRACK_DOTS).coerceAtLeast(1)
    val shown = track.filterIndexed { index, _ -> index % step == 0 }
    Box(modifier) {
        NextcloudMap(state = state, modifier = Modifier.fillMaxSize()) {
            shown.forEachIndexed { index, point ->
                key("t$index") {
                    Dot(
                        Modifier.placedAt(Position(point.longitude, point.latitude)),
                        MaterialTheme.colorScheme.primary,
                        TRACK_DOT,
                    )
                }
            }
            photos.take(MAX_PHOTOS).forEachIndexed { index, photo ->
                key("p$index") {
                    Dot(
                        Modifier.placedAt(Position(photo.longitude, photo.latitude)),
                        MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}

private const val MAX_TRACK_DOTS = 400
private const val MAX_PHOTOS = 300
private val TRACK_DOT = 5.dp
private val FIT_PADDING = 24.dp
