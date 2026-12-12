/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A public album (SH-6) for its link: loads it and saves photos to the device. */
@Composable
fun PublicAlbumScreenRoute(
    serverUrl: String,
    token: String,
    images: PublicAlbumImages,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PublicAlbumViewModel =
        hiltViewModel<PublicAlbumViewModel, PublicAlbumViewModel.Factory>(key = "public-album-$serverUrl-$token") {
            it.create(serverUrl, token)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PublicAlbumScreen(
        state = state,
        images = images,
        onClose = onClose,
        onRetry = viewModel::load,
        onSave = viewModel::save,
        onMessageShown = viewModel::messageShown,
        modifier = modifier,
    )
}

/**
 * A public album, read-only, as iOS `PublicAlbumScreen`: title, description and count, then the photos; a tap opens
 * them in a pager ([PublicAlbumViewer]) with "Save to device". Without an account and nothing stored.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublicAlbumScreen(
    state: PublicAlbumUiState,
    images: PublicAlbumImages,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onSave: (PublicPhoto) -> Unit,
    modifier: Modifier = Modifier,
    onMessageShown: () -> Unit = {},
    initialViewing: Long? = null,
) {
    var viewing by rememberSaveable { mutableStateOf(initialViewing) }
    val snackbar = remember { SnackbarHostState() }
    val saved = stringResource(R.string.public_album_saved)
    val saveFailed = stringResource(R.string.public_album_save_failed)
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(if (message == PublicAlbumUiState.Message.SAVED) saved else saveFailed)
        onMessageShown()
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(state.album?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.public_album_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        val album = state.album
        when {
            album != null -> PublicAlbumGrid(
                album = album,
                images = images,
                onOpen = { viewing = it.fileId },
                modifier = Modifier.padding(padding),
            )

            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            else -> StateMessage(
                icon = Icons.Outlined.LinkOff,
                title = stringResource(R.string.public_album_unavailable),
                message = stringResource(failureMessage(state.failure), state.link.host),
                action = StateAction(stringResource(R.string.public_album_retry), onRetry)
                    .takeIf { state.failure != PublicAlbumUiState.Failure.NOT_FOUND },
                modifier = Modifier.padding(padding),
            )
        }
    }
    val photos = state.album?.photos.orEmpty()
    val start = photos.indexOfFirst { it.fileId == viewing }
    if (start >= 0) {
        BackHandler { viewing = null }
        PublicAlbumViewer(
            photos = photos,
            start = start,
            images = images,
            saving = state.saving,
            onSave = onSave,
            onClose = { viewing = null },
        )
    }
}

private fun failureMessage(failure: PublicAlbumUiState.Failure?) = when (failure) {
    PublicAlbumUiState.Failure.NOT_FOUND -> R.string.public_album_not_found
    PublicAlbumUiState.Failure.UNREACHABLE -> R.string.public_album_unreachable
    PublicAlbumUiState.Failure.UNTRUSTED -> R.string.public_album_untrusted
    PublicAlbumUiState.Failure.OTHER, null -> R.string.public_album_failed
}

@Composable
private fun PublicAlbumGrid(
    album: PublicAlbum,
    images: PublicAlbumImages,
    onOpen: (PublicPhoto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dates = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TILE_MIN),
        horizontalArrangement = Arrangement.spacedBy(TILE_SPACING),
        verticalArrangement = Arrangement.spacedBy(TILE_SPACING),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { PublicAlbumHeader(album) }
        items(album.photos, key = { it.fileId }) { photo ->
            val date = dates.format(Instant.ofEpochSecond(photo.captureTime).atZone(ZoneId.systemDefault()))
            val description = stringResource(
                if (photo.isVideo) R.string.public_album_video else R.string.public_album_photo,
                date,
            )
            Box(
                Modifier
                    .aspectRatio(1f)
                    .clickable(role = Role.Image, onClickLabel = stringResource(R.string.public_album_open)) {
                        onOpen(photo)
                    }
                    .semantics { contentDescription = description },
            ) {
                images.Image(photo, TILE_PIXELS, ContentScale.Crop, Modifier.fillMaxSize())
                if (photo.isVideo) {
                    Icon(
                        Icons.Outlined.PlayCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PublicAlbumHeader(album: PublicAlbum) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            album.title,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        album.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        val count = pluralStringResource(R.plurals.albums_items, album.photos.size, album.photos.size)
        Text(
            listOfNotNull(album.location, count).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The photos of a public album one at a time, as iOS `PublicViewer`: swipe, "Save to device", close. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublicAlbumViewer(
    photos: List<PublicPhoto>,
    start: Int,
    images: PublicAlbumImages,
    saving: Long?,
    onSave: (PublicPhoto) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pager = rememberPagerState(initialPage = start) { photos.size }
    val current = photos.getOrNull(pager.currentPage)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, key = { photos[it].fileId }, modifier = Modifier.fillMaxSize()) { page ->
            images.Image(photos[page], FULL_PIXELS, ContentScale.Fit, Modifier.fillMaxSize())
        }
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Black.copy(alpha = CHROME_ALPHA),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
            title = { Text(current?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.public_album_close))
                }
            },
            actions = {
                if (current != null) {
                    IconButton(onClick = { onSave(current) }, enabled = saving == null) {
                        if (saving != null) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Outlined.Download,
                                contentDescription = stringResource(R.string.public_album_save),
                            )
                        }
                    }
                }
            },
        )
    }
}

private val TILE_MIN = 110.dp
private val TILE_SPACING = 2.dp
private const val TILE_PIXELS = 256
private const val FULL_PIXELS = 4096
private const val CHROME_ALPHA = 0.4f
