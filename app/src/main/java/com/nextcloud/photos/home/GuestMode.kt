/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import android.app.ActivityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.guest.GuestModeStore
import com.nextcloud.photos.core.data.guest.GuestShow
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.ui.LocalDeviceAuthenticator
import com.nextcloud.photos.core.ui.pinForGuest
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.viewer.ViewerImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nextcloud.photos.core.ui.R as CoreUiR

/** The show and its photos, read from the index in the show's order. */
data class GuestState(val show: GuestShow?, val items: List<MediaItem> = emptyList(), val checked: Boolean = false)

/** Guest Mode over the whole app (SPEC §8, as iOS §16.8.3). */
@HiltViewModel
class GuestModeHostViewModel @Inject constructor(
    private val store: GuestModeStore,
    private val library: LibraryRepository,
) : ViewModel() {
    val state: StateFlow<GuestState> = store.show.flatMapLatest { show ->
        if (show == null) {
            flowOf(GuestState(null, checked = true))
        } else {
            flow {
                emit(GuestState(show, checked = true))
                val byId = library.items(AccountId(show.account), show.items).associateBy { it.fileId }
                emit(GuestState(show, show.items.mapNotNull { byId[it] }, checked = true))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, GuestState(null))

    fun end() {
        viewModelScope.launch { store.end() }
    }
}

/**
 * Only the album's or memory's photos as they were when Guest Mode started: a grid and a viewer with paging. No
 * sharing, deleting, info, favourites, editing, other albums, search, settings or account switching; links and
 * notifications open nothing. "End Guest Mode" asks for the device's fingerprint, face or screen lock (at once
 * without one), and lets go of the screen pinning.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuestModeScreen(state: GuestState, covers: PlaceCovers, image: ViewerImage, onEnd: () -> Unit) {
    val show = state.show ?: return
    val activity = LocalActivity.current
    val context = LocalContext.current
    // Back in Guest Mode after the app was closed: pinned again.
    LaunchedEffect(show.startedAt) {
        val manager = context.getSystemService(ActivityManager::class.java)
        if (manager?.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) activity?.pinForGuest()
    }
    val authenticator = LocalDeviceAuthenticator.current
    val end = {
        runCatching { activity?.stopLockTask() }
        onEnd()
    }
    val prompt = authenticator.rememberPrompt(stringResource(CoreUiR.string.guest_end)) { granted ->
        if (granted) end()
    }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    // Nothing behind Guest Mode to go back to.
    BackHandler { open = null }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(show.title, maxLines = 1)
                        Text(
                            show.subtitle ?: stringResource(CoreUiR.string.guest_mode),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { if (authenticator.isAvailable(context)) prompt() else end() }) {
                        Text(stringResource(CoreUiR.string.guest_end))
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(TILE_MIN),
            contentPadding = PaddingValues(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            itemsIndexed(state.items, key = { _, item -> item.fileId }) { index, item ->
                Box(Modifier.aspectRatio(1f).clickable { open = index }) {
                    covers.Cover(item.fileId, item.etag, item.blurHash, Modifier.matchParentSize())
                }
            }
        }
    }
    open?.let { start -> GuestViewer(state.items, start, image, onClose = { open = null }) }
}

/** The viewer of Guest Mode: the photos one by one, swiped, on black; nothing but closing. */
@Composable
private fun GuestViewer(items: List<MediaItem>, start: Int, image: ViewerImage, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { items.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].fileId }) { page ->
            image.Content(items[page], zoomed = false, local = null, modifier = Modifier.fillMaxSize())
        }
        IconButton(onClick = onClose, modifier = Modifier.safeDrawingPadding().align(Alignment.TopStart)) {
            Icon(Icons.Default.Close, stringResource(CoreUiR.string.guest_close), tint = Color.White)
        }
    }
}

private val TILE_MIN = 110.dp
