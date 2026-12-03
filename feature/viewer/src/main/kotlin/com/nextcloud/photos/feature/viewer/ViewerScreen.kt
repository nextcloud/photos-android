/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind

/**
 * The full-screen viewer (SPEC §7.2): pager over the timeline (VW-1), zoom, swipe down to close, videos and Live
 * Photos (VW-2), favourite, info and delete with Undo (VW-3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerRoute(
    fileId: Long,
    image: ViewerImage,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ViewerViewModel = hiltViewModel<ViewerViewModel, ViewerViewModel.Factory> { it.create(fileId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    val ids = state.fileIds
    val startPage = remember(state.loaded) { ids.indexOf(viewModel.initialFileId).coerceAtLeast(0) }
    if (ids.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val pager = rememberPagerState(initialPage = startPage) { ids.size }
    val currentId = ids.getOrNull(pager.currentPage.coerceIn(0, ids.lastIndex))
    val current by remember(currentId) { currentId?.let { viewModel.item(it) } ?: kotlinx.coroutines.flow.flowOf(null) }
        .collectAsState(initial = null)
    val snackbar = remember { SnackbarHostState() }
    val deletedText = stringResource(R.string.viewer_deleted)
    val undoText = stringResource(R.string.viewer_undo)
    LaunchedEffect(state.deleted) {
        if (state.deleted == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(deletedText, actionLabel = undoText)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete() else viewModel.dismissDeleted()
    }
    // Swipe down to close (VW-1): the page follows the finger and fades the background.
    var dragY by remember { mutableFloatStateOf(0f) }
    var anyZoomed by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - kotlin.math.abs(dragY) / CLOSE_DISTANCE).coerceIn(0f, 1f)))
            .pointerInput(anyZoomed) {
                if (anyZoomed) return@pointerInput
                detectVerticalDragGestures(
                    onDragEnd = { if (kotlin.math.abs(dragY) > CLOSE_THRESHOLD) onClose() else dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, amount -> dragY += amount }
            },
    ) {
        HorizontalPager(
            state = pager,
            key = { ids[it] },
            beyondViewportPageCount = 1,
            userScrollEnabled = !anyZoomed,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = dragY },
        ) { page ->
            val fileId = ids[page]
            val item by remember(fileId) { viewModel.item(fileId) }.collectAsState(initial = null)
            item?.let {
                Page(
                    item = it,
                    isCurrent = page == pager.currentPage,
                    image = image,
                    viewModel = viewModel,
                    onTap = viewModel::toggleChrome,
                    onZoomChanged = { zoomed -> if (page == pager.currentPage) anyZoomed = zoomed },
                )
            }
        }
        AnimatedVisibility(state.chromeVisible && dragY == 0f, enter = fadeIn(), exit = fadeOut()) {
            ViewerTopBar(current, onClose, viewModel)
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
    if (state.infoVisible) {
        current?.let { InfoSheet(it, onDismiss = { viewModel.showInfo(false) }) }
    }
}

/** Close, favourite, info and delete over the photo (VW-3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerTopBar(current: MediaItem?, onClose: () -> Unit, viewModel: ViewerViewModel) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Black.copy(alpha = CHROME_ALPHA),
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White,
        ),
        title = {},
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.viewer_close))
            }
        },
        actions = {
            current?.let { item ->
                IconButton(onClick = { viewModel.toggleFavorite(item) }) {
                    Icon(
                        if (item.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(
                            if (item.favorite) R.string.viewer_unfavorite else R.string.viewer_favorite,
                        ),
                    )
                }
                IconButton(onClick = { viewModel.showInfo(true) }) {
                    Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.viewer_info))
                }
                IconButton(onClick = { viewModel.delete(item) }) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.viewer_delete))
                }
            }
        },
    )
}

@Composable
private fun Page(
    item: MediaItem,
    isCurrent: Boolean,
    image: ViewerImage,
    viewModel: ViewerViewModel,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val zoom = remember(item.fileId) { ZoomState() }
    LaunchedEffect(isCurrent) { if (!isCurrent) zoom.reset() }
    LaunchedEffect(zoom.isZoomed) { onZoomChanged(zoom.isZoomed) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (item.kind == MediaKind.VIDEO) {
            val client by produceState<okhttp3.OkHttpClient?>(null) { value = viewModel.httpClient() }
            val url by produceState<String?>(null, item.fileId) { value = viewModel.davUrl(item) }
            val http = client
            val src = url
            if (http != null && src != null) {
                VideoPlayer(url = src, client = http, playing = isCurrent, modifier = Modifier.fillMaxSize())
            }
        } else {
            var playingLive by remember { mutableStateOf(false) }
            image.Content(item, zoom.isZoomed, Modifier.fillMaxSize().zoomable(zoom, onTap))
            if (item.isLivePhoto) LivePhoto(item, viewModel, playingLive) { playingLive = it }
        }
    }
}

/** Live Photos and motion photos play their motion part while held (SPEC §5.4). */
@Composable
private fun LivePhoto(item: MediaItem, viewModel: ViewerViewModel, playing: Boolean, onPlaying: (Boolean) -> Unit) {
    val video by produceState<MediaItem?>(null, item.fileId) { value = viewModel.livePhotoVideo(item) }
    val client by produceState<okhttp3.OkHttpClient?>(null) { value = viewModel.httpClient() }
    val url by produceState<String?>(null, video) { value = video?.let { viewModel.davUrl(it) } }
    Box(Modifier.fillMaxSize()) {
        val http = client
        val src = url
        if (playing && http != null && src != null) {
            VideoPlayer(
                url = src,
                client = http,
                playing = true,
                controls = false,
                muted = false,
                modifier = Modifier.fillMaxSize(),
                onEnded = { onPlaying(false) },
            )
        }
        AssistChip(
            onClick = {},
            label = { Text(stringResource(R.string.viewer_live)) },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        onPlaying(true)
                        tryAwaitRelease()
                        onPlaying(false)
                    })
                },
        )
    }
}

private const val CLOSE_DISTANCE = 1200f
private const val CLOSE_THRESHOLD = 250f
private const val CHROME_ALPHA = 0.4f
