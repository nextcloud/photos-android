/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.domain.map.MapPoint
import com.nextcloud.photos.core.domain.map.MapTimeline
import com.nextcloud.photos.core.domain.map.PhotoCluster
import com.nextcloud.photos.core.domain.map.PhotoClusterIndex
import com.nextcloud.photos.core.model.MapArea
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

/** What the map shows (MP-1): its area and zoom, as MapLibre reports them (longitudes may pass ±180°). */
data class MapViewport(val west: Double, val south: Double, val east: Double, val north: Double, val zoom: Double)

/** Where the map opens: around all geotagged photos, or at a place (the info pane's map, MP-2). */
sealed interface MapCamera {
    data class Fit(val west: Double, val south: Double, val east: Double, val north: Double) : MapCamera

    data class Center(val latitude: Double, val longitude: Double, val zoom: Double = PLACE_ZOOM) : MapCamera

    companion object {
        /** About a city district. */
        const val PLACE_ZOOM = 14.0

        val WORLD: MapCamera = Center(latitude = 30.0, longitude = 0.0, zoom = 1.0)
    }
}

/** The map of Places (MP-1, as iOS `MapScreen`). */
data class MapUiState(
    val loaded: Boolean = false,
    /** Geotagged photos of the whole library, all time. */
    val photoCount: Int = 0,
    /** The months of the time range slider; null without geotagged photos. */
    val timeline: MapTimeline? = null,
    /** The months shown, both counted; null: all time. */
    val range: IntRange? = null,
    val clusters: List<PhotoCluster> = emptyList(),
    val camera: MapCamera = MapCamera.WORLD,
) {
    /** The time range of the slider as epoch seconds (end excluded); null: all time. */
    val period: LongRange? get() = range?.let { timeline?.period(it.first, it.last) }
}

/**
 * The map's markers (MP-1): every geotagged photo of the index, within the chosen months, clustered for the camera's
 * zoom and area ([PhotoClusterIndex], built off the main thread when the photos or the months change; a camera move
 * only looks the clusters up).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MapViewModel @Inject constructor(
    accounts: AccountRepository,
    places: PlaceRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val zone = ZoneId.systemDefault()

    private val points = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else places.mapPoints(account.id)
    }

    private val timeline = points.map { points ->
        points?.let { MapTimeline.of(it.minOfOrNull(MapPoint::time), it.maxOfOrNull(MapPoint::time), zone) }
    }

    private val range = MutableStateFlow(
        savedState.get<IntArray>(KEY_RANGE)?.takeIf { it.size == 2 }?.let { it[0]..it[1] },
    )
    private val focus = MutableStateFlow(savedState.get<DoubleArray>(KEY_FOCUS)?.let { MapCamera.Center(it[0], it[1]) })
    private val viewport = MutableStateFlow<MapViewport?>(null)

    /** The index of the photos within the months shown, with the photos for the areas of markers. */
    private val index = combine(points, timeline, range) { points, timeline, range ->
        if (points == null) return@combine null
        val period = range?.let { timeline?.period(it.first, it.last) }
        val shown = if (period == null) points else points.filter { it.time in period }
        Indexed(PhotoClusterIndex(shown), period)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val clusters = combine(index, viewport) { index, viewport ->
        if (index == null || viewport == null) {
            emptyList()
        } else {
            index.index.clusters(viewport.west, viewport.south, viewport.east, viewport.north, viewport.zoom)
        }
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<MapUiState> = combine(points, timeline, range, clusters, focus) {
            points,
            timeline,
            range,
            clusters,
            focus,
        ->
        MapUiState(
            loaded = points != null,
            photoCount = points?.size ?: 0,
            timeline = timeline,
            range = range,
            clusters = clusters,
            camera = focus ?: points?.let(::fit) ?: MapCamera.WORLD,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MapUiState())

    /** Opens the map at a photo's location (MP-2) instead of around all photos. */
    fun focus(latitude: Double, longitude: Double) {
        val center = MapCamera.Center(latitude, longitude)
        if (focus.value == center) return
        savedState[KEY_FOCUS] = doubleArrayOf(latitude, longitude)
        focus.value = center
    }

    fun setViewport(value: MapViewport) {
        viewport.value = value
    }

    /** The months [from] to [to] (both counted, [MapTimeline] indexes); all months: no time range. */
    fun setRange(from: Int, to: Int) {
        val timeline = state.value.timeline ?: return
        val months = timeline.clamp(from, to)
        val value = months.takeUnless { timeline.isAll(it.first, it.last) }
        savedState[KEY_RANGE] = value?.let { intArrayOf(it.first, it.last) }
        range.value = value
    }

    /** "All time". */
    fun resetRange() {
        savedState[KEY_RANGE] = null
        range.value = null
    }

    /** The photos of a marker as an area of the map within the time range, for its grid; null when it is gone. */
    fun areaOf(cluster: PhotoCluster): MapArea? {
        val current = index.value ?: return null
        val bounds = current.index.bounds(cluster.key) ?: return null
        return MapArea(
            west = bounds[0] - MARGIN,
            south = bounds[1] - MARGIN,
            east = bounds[2] + MARGIN,
            north = bounds[3] + MARGIN,
            from = current.period?.first,
            to = current.period?.let { it.last + 1 },
        )
    }

    /** "Photos in this area": the visible area within the time range. */
    fun visibleArea(): MapArea? {
        val view = viewport.value ?: return null
        val period = state.value.period
        return MapArea.ofView(
            west = view.west,
            south = view.south,
            east = view.east,
            north = view.north,
            from = period?.first,
            to = period?.let { it.last + 1 },
        )
    }

    private fun fit(points: List<MapPoint>): MapCamera? {
        if (points.isEmpty()) return null
        return MapCamera.Fit(
            west = points.minOf { it.longitude },
            south = points.minOf { it.latitude },
            east = points.maxOf { it.longitude },
            north = points.maxOf { it.latitude },
        )
    }

    private class Indexed(val index: PhotoClusterIndex, val period: LongRange?)

    private companion object {
        const val KEY_RANGE = "range"
        const val KEY_FOCUS = "focus"
        const val STOP_TIMEOUT_MS = 5_000L

        /** A little around a marker's photos, so that the area's query keeps those on its edges. */
        const val MARGIN = 1e-6
    }
}
