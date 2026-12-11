/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.places.ThenAndNow
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.domain.places.TimeLapsePlan
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.ui.video.PreviewBitmaps
import com.nextcloud.photos.core.ui.video.VideoExportDialog
import com.nextcloud.photos.core.ui.video.VideoExportState
import com.nextcloud.photos.core.ui.video.VideoExportViewModel
import com.nextcloud.photos.feature.discover.R

/** "Then and now" of Places (TN-3): all spots, or one spot when [spotId] is given. */
@Composable
fun ThenAndNowRoute(
    spotId: String?,
    covers: PlaceCovers,
    actions: ThenAndNowActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    bitmaps: PreviewBitmaps? = null,
    viewModel: ThenAndNowViewModel = hiltViewModel(),
    export: VideoExportViewModel = hiltViewModel(key = "time-lapse-$spotId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exportState by export.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val fallback = stringResource(R.string.then_and_now_this_place)
    val spot = remember(spotId, state) { spotId?.let(state::spot) }
    if (spotId != null && spot != null) {
        // "Export video…" (as iOS): the time-lapse once through as a video to share or keep.
        val onExport = bitmaps?.let { loader ->
            {
                export.start(TimeLapseVideo.title(spot, fallback)) { output, progress ->
                    TimeLapseVideo.of(spot, state.etags, loader).write(context, output, progress)
                }
            }
        }
        ThenAndNowSpotScreen(
            spot,
            state.etags,
            covers,
            actions,
            onBack,
            modifier,
            onExportVideo = onExport,
            exporting = exportState is VideoExportState.Running,
        )
        VideoExportDialog(export)
    } else if (spotId != null && !state.loaded) {
        // The spot shows once the photos are read (from the viewer, not the list first).
        return
    } else {
        ThenAndNowListScreen(state, covers, actions.onOpenSpot, onBack, modifier)
    }
}

/** The title of a spot: "Lisbon · 2014 · 2019 · 2025" ("This place" without a place name). */
@Composable
fun spotTitle(spot: ThenAndNowSpot): String = ThenAndNow.title(spot, stringResource(R.string.then_and_now_this_place))

/** The row at the top of the places (iOS: in Places and Memories): one spot per place, "See all". */
@Composable
fun ThenAndNowRow(
    state: ThenAndNowUiState,
    covers: PlaceCovers,
    onOpenSpot: (String) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val row = state.row
    if (row.isEmpty()) return
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.then_and_now_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.then_and_now_see_all)) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row, key = { it.id }) { spot ->
                SpotCard(spot, state.etags, covers, onOpenSpot, Modifier.width(ROW_CARD.dp))
            }
        }
    }
}

/** A spot: its first and its last year side by side, the title and the number of photos. */
@Composable
fun SpotCard(
    spot: ThenAndNowSpot,
    etags: Map<Long, String>,
    covers: PlaceCovers,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.medium
    Column(modifier.clip(shape).clickable(role = Role.Button) { onOpen(spot.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(spot.years.first(), spot.years.last()).forEach { year ->
                Box(Modifier.weight(1f).aspectRatio(PORTRAIT)) {
                    covers.Cover(year.cover, etags[year.cover].orEmpty(), null, Modifier.fillMaxSize())
                    YearLabel(year.year, Modifier.align(Alignment.BottomStart))
                }
            }
        }
        Text(
            spotTitle(spot),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
        )
        Text(
            pluralStringResource(R.plurals.places_photo_count, spot.itemCount, spot.itemCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
        )
    }
}

@Composable
private fun YearLabel(year: Int, modifier: Modifier = Modifier, large: Boolean = false) {
    Text(
        year.toString(),
        color = Color.White,
        style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.labelLarge,
        modifier = modifier
            .padding(if (large) 24.dp else 6.dp)
            .background(Color.Black.copy(alpha = LABEL_ALPHA), MaterialTheme.shapes.small)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Every spot, the best first (TN-3 "See all"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThenAndNowListScreen(
    state: ThenAndNowUiState,
    covers: PlaceCovers,
    onOpenSpot: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.then_and_now_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        if (state.loaded && state.spots.isEmpty()) {
            StateMessage(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.then_and_now_empty_title),
                message = stringResource(R.string.then_and_now_empty_message),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(LIST_CARD.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            items(state.spots, key = { it.id }) { spot -> SpotCard(spot, state.etags, covers, onOpenSpot) }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.places_back))
    }
}

/**
 * One spot (TN-3): the years side by side, two at a time on phones and scrolling sideways, each opening its photos in
 * the viewer; "Play time-lapse" and "All photos from here".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThenAndNowSpotScreen(
    spot: ThenAndNowSpot,
    etags: Map<Long, String>,
    covers: PlaceCovers,
    actions: ThenAndNowActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onExportVideo: (() -> Unit)? = null,
    exporting: Boolean = false,
) {
    var playing by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(spotTitle(spot), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                items(spot.years, key = { it.year }) { year ->
                    Column(
                        Modifier
                            .fillParentMaxWidth(if (spot.years.size > 1) HALF_WIDTH else 1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button) {
                                actions.onOpenPhoto(year.cover, ThenAndNow.area(spot, year.year))
                            },
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(PORTRAIT)) {
                            covers.Cover(year.cover, etags[year.cover].orEmpty(), null, Modifier.fillMaxSize())
                            YearLabel(year.year, Modifier.align(Alignment.BottomStart))
                        }
                        Text(
                            pluralStringResource(R.plurals.places_photo_count, year.items.size, year.items.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(4.dp),
                        )
                    }
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { playing = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.then_and_now_play))
                }
                onExportVideo?.let { export ->
                    OutlinedButton(onClick = export, enabled = !exporting, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Movie, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.then_and_now_export_video))
                    }
                }
                OutlinedButton(
                    onClick = { actions.onOpenArea(ThenAndNow.area(spot)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(stringResource(R.string.then_and_now_all_photos))
                }
            }
        }
    }
    if (playing) {
        Dialog(onDismissRequest = { playing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            TimeLapsePlayer(spot, etags, covers, onClose = { playing = false })
        }
    }
}

/**
 * The time-lapse (TN-4): each year's photo held, cross-fading into the next with a slow zoom ([TimeLapsePlan]),
 * looping, the year large in the lower left. A dissolve without zoom when animations are off; a tap pauses.
 */
@Composable
fun TimeLapsePlayer(
    spot: ThenAndNowSpot,
    etags: Map<Long, String>,
    covers: PlaceCovers,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    startAt: Double = 0.0,
    animate: Boolean = true,
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val plan = remember(spot, reduceMotion) { TimeLapsePlan.player(spot.years.size, reduceMotion) }
    var time by remember { mutableDoubleStateOf(startAt) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(paused, animate) {
        if (paused || !animate) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            time += (now - last) / NANOS
            last = now
        }
    }
    val moment = plan.moment(time)
    Box(
        modifier.fillMaxSize().background(Color.Black).clickable(role = Role.Button) { paused = !paused },
    ) {
        val from = spot.years[moment.from]
        val to = spot.years[moment.to]
        covers.Cover(
            from.cover,
            etags[from.cover].orEmpty(),
            null,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = moment.fromScale.toFloat()
                scaleY = moment.fromScale.toFloat()
            },
        )
        if (moment.mix > 0) {
            covers.Cover(
                to.cover,
                etags[to.cover].orEmpty(),
                null,
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = moment.mix.toFloat()
                    scaleX = moment.toScale.toFloat()
                    scaleY = moment.toScale.toFloat()
                },
            )
        }
        YearLabel(spot.years[moment.captioned].year, Modifier.align(Alignment.BottomStart), large = true)
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
            Icon(Icons.Outlined.Close, stringResource(R.string.then_and_now_close), tint = Color.White)
        }
    }
}

private const val ROW_CARD = 260
private const val LIST_CARD = 300
private const val PORTRAIT = 3f / 4f
private const val HALF_WIDTH = 0.5f
private const val LABEL_ALPHA = 0.45f
private const val NANOS = 1_000_000_000.0
