/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.android.common.ui.map.PhotoMapMarker
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.map.MapTimeline
import com.nextcloud.photos.core.domain.map.PhotoCluster
import com.nextcloud.photos.feature.discover.R
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * The map of all geotagged photos (MP-1, as iOS `MapScreen`): markers with the newest photo and the count, merged
 * where they would cover each other; a tap opens the photo, or the photos of a marker as a grid. "Time range" shows
 * two month sliders; markers and grids follow them. "Photos in this area" opens the visible ones as a grid.
 *
 * @param latitude with [longitude]: open the map there (the info pane's map, MP-2) instead of around all photos
 */
@Composable
fun PhotoMapRoute(
    surface: PhotoMapSurface,
    covers: PlaceCovers,
    actions: MapActions,
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit = { Text(stringResource(R.string.places_map_title)) },
    onBack: (() -> Unit)? = null,
    onShowGrid: (() -> Unit)? = null,
    latitude: Double? = null,
    longitude: Double? = null,
    viewModel: MapViewModel = hiltViewModel(),
) {
    LaunchedEffect(latitude, longitude) {
        if (latitude != null && longitude != null) viewModel.focus(latitude, longitude)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    PhotoMapScreen(
        state = state,
        surface = surface,
        covers = covers,
        onViewport = viewModel::setViewport,
        onRange = viewModel::setRange,
        onResetRange = viewModel::resetRange,
        onMarker = { cluster ->
            val area = viewModel.areaOf(cluster) ?: return@PhotoMapScreen
            if (cluster.count == 1) actions.onOpenPhoto(cluster.cover, area) else actions.onOpenArea(area)
        },
        onPhotosInArea = { viewModel.visibleArea()?.let(actions.onOpenArea) },
        modifier = modifier,
        title = title,
        onBack = onBack,
        onShowGrid = onShowGrid,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoMapScreen(
    state: MapUiState,
    surface: PhotoMapSurface,
    covers: PlaceCovers,
    onViewport: (MapViewport) -> Unit,
    onRange: (from: Int, to: Int) -> Unit,
    onResetRange: () -> Unit,
    onMarker: (PhotoCluster) -> Unit,
    onPhotosInArea: () -> Unit,
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit = { Text(stringResource(R.string.places_map_title)) },
    onBack: (() -> Unit)? = null,
    onShowGrid: (() -> Unit)? = null,
    initialTimeRange: Boolean = false,
) {
    var showRange by rememberSaveable { mutableStateOf(initialTimeRange) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = title,
                navigationIcon = {
                    onBack?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.places_back))
                        }
                    }
                },
                actions = {
                    if (state.timeline != null) {
                        IconToggleButton(checked = showRange, onCheckedChange = { showRange = it }) {
                            Icon(Icons.Outlined.DateRange, stringResource(R.string.places_time_range))
                        }
                    }
                    onShowGrid?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.Outlined.GridView, stringResource(R.string.places_show_grid))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            surface.Map(
                modifier = Modifier.fillMaxSize().testTag(MAP_TAG),
                camera = state.camera,
                clusters = state.clusters,
                contentPadding = PaddingValues(bottom = if (showRange) RANGE_PANEL_HEIGHT else AREA_BUTTON_SPACE),
                onViewport = onViewport,
            ) { cluster, markerModifier ->
                Marker(cluster, covers, onMarker, markerModifier)
            }
            if (state.loaded && state.photoCount == 0) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = SCRIM)) {
                    StateMessage(
                        icon = Icons.Outlined.LocationOff,
                        title = stringResource(R.string.places_map_empty_title),
                        message = stringResource(R.string.places_map_empty_message),
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                if (state.photoCount > 0) {
                    Button(
                        onClick = onPhotosInArea,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp),
                    ) {
                        Text(stringResource(R.string.places_photos_in_area))
                    }
                }
                val timeline = state.timeline
                if (showRange && timeline != null) {
                    TimeRangePanel(timeline, state.range, onRange, onResetRange)
                }
            }
        }
    }
}

@Composable
private fun Marker(cluster: PhotoCluster, covers: PlaceCovers, onMarker: (PhotoCluster) -> Unit, modifier: Modifier) {
    PhotoMapMarker(
        count = cluster.count,
        description = pluralStringResource(R.plurals.places_marker_photos, cluster.count, cluster.count),
        onClick = { onMarker(cluster) },
        modifier = modifier,
    ) {
        covers.Cover(cluster.cover, cluster.coverEtag, null, Modifier.fillMaxSize())
    }
}

/**
 * The time range (MP-1, as iOS): the months from the oldest to the newest geotagged photo on one slider with two
 * thumbs, the chosen months as the title, "All time" to reset.
 */
@Composable
private fun TimeRangePanel(timeline: MapTimeline, range: IntRange?, onRange: (Int, Int) -> Unit, onReset: () -> Unit) {
    val months = range ?: 0..timeline.months - 1
    // The thumbs follow the finger; the map follows when they are let go.
    var dragging by remember(months) { mutableStateOf(months.first.toFloat()..months.last.toFloat()) }
    Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.places_time_range),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        rangeTitle(timeline, dragging.start.roundToInt(), dragging.endInclusive.roundToInt()),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                TextButton(onClick = onReset, enabled = range != null) {
                    Text(stringResource(R.string.places_all_time))
                }
            }
            if (timeline.months > 1) {
                RangeSlider(
                    value = dragging,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        onRange(dragging.start.roundToInt(), dragging.endInclusive.roundToInt())
                    },
                    valueRange = 0f..(timeline.months - 1).toFloat(),
                    steps = (timeline.months - 2).coerceAtLeast(0),
                    modifier = Modifier.testTag(RANGE_TAG),
                )
            }
        }
    }
}

/** "March 2021 – June 2023", or one month. */
private fun rangeTitle(timeline: MapTimeline, from: Int, to: Int): String {
    val format = DateTimeFormatter.ofPattern("LLLL yyyy")
    val months = timeline.clamp(from, to)
    val first = format.format(timeline.month(months.first))
    if (months.first == months.last) return first
    return "$first – ${format.format(timeline.month(months.last))}"
}

/** Test tags of the map and the time range slider (screenshot and emulator tests). */
const val MAP_TAG = "places-map"
const val RANGE_TAG = "places-time-range"

private val RANGE_PANEL_HEIGHT = 160.dp
private val AREA_BUTTON_SPACE = 64.dp
private const val SCRIM = 0.85f
