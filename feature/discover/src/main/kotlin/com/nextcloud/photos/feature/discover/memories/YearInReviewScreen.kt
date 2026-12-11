/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.ui.rememberReducedMotion
import com.nextcloud.photos.core.ui.video.VideoExportDialog
import com.nextcloud.photos.core.ui.video.VideoExportViewModel
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import kotlinx.coroutines.launch

/** The year in review of [year] (SPEC §8, as iOS §15.1 MF-3). */
@Composable
fun YearInReviewRoute(
    year: Int,
    photos: PlaceCovers,
    onBack: () -> Unit,
    onPlayFilm: (memoryId: String) -> Unit,
    modifier: Modifier = Modifier,
    faces: PersonCovers = PersonCovers.None,
    viewModel: YearInReviewViewModel = hiltViewModel(key = "year-$year"),
    export: VideoExportViewModel = hiltViewModel(key = "year-video-$year"),
) {
    LaunchedEffect(year) { viewModel.load(year) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.year_review_title, year.toString())
    val shareTitle = stringResource(R.string.year_review_share)
    YearInReviewScreen(
        year,
        state,
        photos,
        onBack,
        onPlayFilm = { onPlayFilm("recap-$year") },
        modifier = modifier,
        faces = faces,
        onShareImages = { cards ->
            scope.launch {
                val files = YearCardsExport.writeImages(context, cards, title)
                context.startActivity(YearCardsExport.shareImages(context, files, shareTitle))
            }
        },
        onExportVideo = { cards ->
            export.start(title) { output, progress -> YearCardsExport.writeVideo(context, cards, output, progress) }
        },
    )
    VideoExportDialog(export)
}

/**
 * Swipeable story-shaped cards (as iOS `YearInReviewScreen`): the year's numbers, each card scaled to fit, page dots;
 * the top bar plays the year's film (its recap memory).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearInReviewScreen(
    year: Int,
    state: YearInReviewUiState,
    photos: PlaceCovers,
    onBack: () -> Unit,
    onPlayFilm: () -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int = 0,
    faces: PersonCovers = PersonCovers.None,
    onShareImages: ((List<Bitmap>) -> Unit)? = null,
    onExportVideo: ((List<Bitmap>) -> Unit)? = null,
) {
    val layers = remember { mutableStateMapOf<Int, GraphicsLayer>() }
    val scope = rememberCoroutineScope()

    // The cards as drawn (at the screen's size), for "Share cards as images…" and "Export video…" (as iOS).
    fun withCards(action: (List<Bitmap>) -> Unit) {
        val count = state.review?.cards?.size ?: return
        scope.launch {
            val cards = (0 until count).mapNotNull { layers[it]?.toImageBitmap()?.asAndroidBitmap() }
            if (cards.size == count) action(cards)
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.year_review_title, year.toString())) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.memories_back))
                    }
                },
                actions = {
                    if (state.review != null) {
                        IconButton(onClick = onPlayFilm) {
                            Icon(Icons.Default.PlayArrow, stringResource(R.string.year_review_play_film))
                        }
                        ShareMenu(
                            onShareImages = onShareImages?.let { share -> { withCards(share) } },
                            onExportVideo = onExportVideo?.let { export -> { withCards(export) } },
                        )
                    }
                },
            )
        },
    ) { padding ->
        val review = state.review
        when {
            !state.loaded -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            review == null -> StateMessage(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.year_review_empty),
                message = "",
                modifier = Modifier.padding(padding),
            )

            else -> {
                val cards = review.cards
                val pager = rememberPagerState(initialPage) { cards.size }
                val capturing = onShareImages != null || onExportVideo != null
                val content = YearCardContent(review, state.etags, photos, state.faces, faces)
                // Numbers count up on the card shown, each time it is shown (as iOS); not with reduced motion.
                val reducedMotion = rememberReducedMotion()
                Column(Modifier.fillMaxSize().padding(padding)) {
                    HorizontalPager(
                        state = pager,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
                        pageSpacing = 12.dp,
                        // Every card stays drawn so that all can be shared.
                        beyondViewportPageCount = if (capturing) cards.size else 0,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { page ->
                        val layer = rememberGraphicsLayer()
                        DisposableEffect(layer) {
                            layers[page] = layer
                            onDispose { layers.remove(page) }
                        }
                        Box(Modifier.fillMaxSize().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            YearCard(
                                cards[page],
                                content,
                                animated = page == pager.currentPage && !reducedMotion,
                                modifier = Modifier.drawWithContent {
                                    layer.record { this@drawWithContent.drawContent() }
                                    drawLayer(layer)
                                },
                            )
                        }
                    }
                    PageDots(cards.size, pager.currentPage)
                }
            }
        }
    }
}

/** The top bar's Share menu (as iOS): "Share cards as images…" and "Export video…". */
@Composable
private fun ShareMenu(onShareImages: (() -> Unit)?, onExportVideo: (() -> Unit)?) {
    if (onShareImages == null && onExportVideo == null) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.Share, stringResource(R.string.year_review_share))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            onShareImages?.let { share ->
                DropdownMenuItem(text = { Text(stringResource(R.string.year_review_share_images)) }, onClick = {
                    open = false
                    share()
                })
            }
            onExportVideo?.let { export ->
                DropdownMenuItem(text = { Text(stringResource(R.string.year_review_export_video)) }, onClick = {
                    open = false
                    export()
                })
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    val description = stringResource(R.string.year_review_page, current + 1, count)
    Row(
        Modifier.fillMaxWidth().padding(12.dp).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (index == current) 1f else DOT_ALPHA)
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        }
    }
}

private const val DOT_ALPHA = 0.3f
