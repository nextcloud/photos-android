/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.model.PlaceCountry
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.feature.discover.R

/** The covers of place cards and map markers: a square preview of the photo, BlurHash first when known. */
fun interface PlaceCovers {
    @Composable
    fun Cover(fileId: Long, etag: String, blurHash: String?, modifier: Modifier)

    companion object {
        val None = PlaceCovers { _, _, _, modifier ->
            Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}

/** Map or grid of places (iOS `PlacesMode`). */
enum class PlacesMode { MAP, GRID }

/**
 * Collections › Places (SPEC §7.8, as iOS `PlacesHome`): the map of every geotagged photo and the places the server
 * knows, switched with Map / Grid. Without the server's places list (no Photos places) it is the map alone, made from
 * the photos' GPS on this device.
 */
@Composable
fun PlacesHomeRoute(
    surface: PhotoMapSurface,
    covers: PlaceCovers,
    mapActions: MapActions,
    onOpenPlace: (Place) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onOpenThenAndNow: ((spotId: String?) -> Unit)? = null,
    onOpenTravel: (() -> Unit)? = null,
    viewModel: PlacesViewModel = hiltViewModel(),
    thenAndNow: ThenAndNowViewModel = hiltViewModel(),
    travel: TravelViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val spots by thenAndNow.state.collectAsStateWithLifecycle()
    val trips by travel.state.collectAsStateWithLifecycle()
    var chosen by rememberSaveable { mutableStateOf(PlacesMode.MAP) }
    val mode = if (state.serverPlaces || !state.isEmpty) chosen else PlacesMode.MAP
    val switcher = state.serverPlaces || !state.isEmpty
    val title: @Composable () -> Unit = {
        if (switcher) PlacesModeSwitch(mode, onMode = { chosen = it }) else Text(stringResource(R.string.places_title))
    }
    when (mode) {
        PlacesMode.MAP -> PhotoMapRoute(
            surface = surface,
            covers = covers,
            actions = mapActions,
            modifier = modifier,
            title = title,
            onBack = onBack,
        )

        PlacesMode.GRID -> PlacesScreen(
            state = state,
            covers = covers,
            onOpen = onOpenPlace,
            onRefresh = viewModel::refresh,
            modifier = modifier,
            title = title,
            onBack = onBack,
            header = if (onOpenThenAndNow == null && onOpenTravel == null) {
                null
            } else {
                {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        onOpenTravel?.let { TravelCard(trips, onOpen = it, modifier = Modifier.padding(top = 8.dp)) }
                        onOpenThenAndNow?.let { open ->
                            ThenAndNowRow(spots, covers, onOpenSpot = { open(it) }, onSeeAll = { open(null) })
                        }
                    }
                }
            },
        )
    }
}

/** "Map | Grid" in the top bar (iOS: a segmented picker in the toolbar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesModeSwitch(mode: PlacesMode, onMode: (PlacesMode) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        PlacesMode.entries.forEachIndexed { index, entry ->
            SegmentedButton(
                selected = mode == entry,
                onClick = { onMode(entry) },
                shape = SegmentedButtonDefaults.itemShape(index, PlacesMode.entries.size),
                icon = {},
            ) {
                Text(
                    stringResource(
                        if (entry ==
                            PlacesMode.MAP
                        ) {
                            R.string.places_mode_map
                        } else {
                            R.string.places_mode_grid
                        },
                    ),
                )
            }
        }
    }
}

/**
 * The places as a grid of covers with their counts (iOS PL-1): by country when the places have countries (Photos
 * with the extended API; "Other" for unknown ones), else one grid by count. Places come from the server's list as it
 * is (iOS PL-2), or from the index's place names on servers without it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(
    state: PlacesUiState,
    covers: PlaceCovers,
    onOpen: (Place) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit = { Text(stringResource(R.string.places_title)) },
    onBack: (() -> Unit)? = null,
    selected: String? = null,
    header: (@Composable () -> Unit)? = null,
) {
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
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && state.serverPlaces,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            if (state.loaded && state.isEmpty) {
                StateMessage(
                    icon = Icons.Outlined.Place,
                    title = stringResource(R.string.places_empty_title),
                    message = stringResource(R.string.places_empty_message),
                )
                return@PullToRefreshBox
            }
            val grouped = state.groups.size > 1 || state.groups.firstOrNull()?.code != null
            LazyVerticalGrid(
                columns = GridCells.Adaptive(CARD_MIN),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!state.online) {
                    item(key = "offline", span = { GridItemSpan(maxLineSpan) }) { OfflineBanner() }
                }
                header?.let { content ->
                    item(key = "header", span = { GridItemSpan(maxLineSpan) }) { content() }
                }
                state.groups.forEach { group -> section(group, grouped, covers, onOpen, selected) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.section(
    group: PlaceCountry,
    grouped: Boolean,
    covers: PlaceCovers,
    onOpen: (Place) -> Unit,
    selected: String?,
) {
    if (grouped) {
        item(key = "country-${group.code}", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                group.code?.let { Places.countryName(it) } ?: stringResource(R.string.places_other_country),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp).semantics { heading() },
            )
        }
    }
    items(group.places, key = { "${group.code}/${it.name}" }) { place ->
        PlaceCard(place, covers, onOpen, selected = place.name == selected)
    }
}

/** A place: its cover, its name and the number of photos. */
@Composable
fun PlaceCard(place: Place, covers: PlaceCovers, onOpen: (Place) -> Unit, selected: Boolean = false) {
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier
            .clip(shape)
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .clickable(role = Role.Button) { onOpen(place) },
    ) {
        val cover = place.cover
        val image = Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
        if (cover != null) {
            covers.Cover(cover, place.coverEtag, place.coverBlurHash, image)
        } else {
            Box(image.background(MaterialTheme.colorScheme.surfaceVariant)) {
                Icon(
                    Icons.Outlined.Map,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp).fillMaxSize(),
                )
            }
        }
        Text(
            place.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
        )
        Text(
            pluralStringResource(R.plurals.places_photo_count, place.itemCount, place.itemCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
        )
    }
}

private val CARD_MIN = 150.dp
