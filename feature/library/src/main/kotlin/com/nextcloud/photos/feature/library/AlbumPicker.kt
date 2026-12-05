/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.FailureMessage
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.OfflineMessage
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/**
 * "Add photos" inside an album (SPEC AL-4, as iOS `PhotoPickerSheet`): the library's own grid with its zoom levels,
 * always selecting, without the photos already in the album and without files shared with the user (the server only
 * takes own files; a line says so when some are left out). The count of picked photos and Add stay at the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumPickerScreen(
    state: LibraryUiState,
    images: TileImageLoader,
    onColumns: (Int) -> Unit,
    onZoom: (LibraryZoomLevel) -> Unit,
    actions: PickerActions,
    modifier: Modifier = Modifier,
) {
    var refreshRequested by rememberSaveable { mutableStateOf(false) }
    if (!state.sync.running) refreshRequested = false
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_picker_cancel))
                    }
                },
                title = {
                    val name = state.album?.name.orEmpty()
                    Text(
                        stringResource(R.string.library_picker_title, name),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        },
        bottomBar = { PickerBar(state.selection.size, actions) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val banner = state.banner) {
                LibraryBanner.Offline -> OfflineBanner()
                is LibraryBanner.Failed -> FailureBanner(banner.failure, actions.onRefresh, onLogIn = actions.onLogIn)
                null -> Unit
            }
            if (state.sharedLeftOut > 0) SharedNote(state.sharedLeftOut)
            PullToRefreshBox(
                isRefreshing = refreshRequested && state.sync.running,
                onRefresh = {
                    refreshRequested = true
                    actions.onRefresh()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                PickerBody(state, images, onColumns, onZoom, actions)
            }
        }
    }
}

@Composable
private fun PickerBody(
    state: LibraryUiState,
    images: TileImageLoader,
    onColumns: (Int) -> Unit,
    onZoom: (LibraryZoomLevel) -> Unit,
    actions: PickerActions,
) {
    when (val content = state.content) {
        LibraryContent.Blank -> Unit

        LibraryContent.FirstSync -> LibrarySkeleton(state.sync, state.columns)

        LibraryContent.Offline -> OfflineMessage()

        is LibraryContent.Failed ->
            FailureMessage(content.failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)

        LibraryContent.Empty -> StateMessage(
            icon = Icons.Outlined.PhotoLibrary,
            title = stringResource(R.string.library_picker_empty_title),
            message = stringResource(R.string.library_picker_empty_message),
        )

        LibraryContent.Photos -> {
            // A tap selects; in Years, Months and Days too (there a tap would open the viewer).
            val toggle = { id: Long ->
                actions.onSelection(if (id in state.selection) state.selection - id else state.selection + id)
            }
            LibraryPhotos(
                state = state,
                images = images,
                onColumns = onColumns,
                onOpenPhoto = toggle,
                onZoom = onZoom,
                selection = SelectionActions(
                    onChange = actions.onSelection,
                    onClear = { actions.onSelection(emptySet()) },
                ),
                requestDelete = {},
            )
        }
    }
}

/** Shared photos are not offered: only the user's own files can be in their albums (iOS AL-4). */
@Composable
private fun SharedNote(count: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            pluralStringResource(R.plurals.library_picker_shared, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How many are picked, Deselect all, and Add. */
@Composable
private fun PickerBar(count: Int, actions: PickerActions) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                if (count == 0) {
                    stringResource(R.string.library_picker_hint)
                } else {
                    pluralStringResource(R.plurals.library_selected, count, count)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (count ==
                    0
                ) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (count > 0) {
                TextButton(onClick = { actions.onSelection(emptySet()) }) {
                    Text(stringResource(R.string.library_picker_deselect))
                }
            }
            Button(onClick = actions.onAdd, enabled = count > 0) {
                Text(
                    if (count == 0) {
                        stringResource(R.string.library_picker_add)
                    } else {
                        pluralStringResource(R.plurals.library_picker_add_count, count, count)
                    },
                )
            }
        }
    }
}
