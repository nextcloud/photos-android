/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Album

/**
 * "Add to album" for a selection or the viewer's photo (AL-4): the albums, newest first, and "New album", which creates
 * one with the photos in it. The sheet closes on a choice; the result shows as [AlbumsUiState.added].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToAlbumSheet(
    fileIds: List<Long>,
    covers: AlbumCovers,
    onDismiss: () -> Unit,
    viewModel: AlbumsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        AlbumNameDialog(
            title = stringResource(R.string.albums_new),
            confirmLabel = stringResource(R.string.albums_create),
            nameError = { viewModel.nameError(it) },
            onConfirm = { input ->
                creating = false
                viewModel.createWith(input.name, fileIds)
                onDismiss()
            },
            onDismiss = { creating = false },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        AddToAlbumContent(
            // Own photos can be added to albums shared with the user too (SH-3).
            albums = state.albums + state.shared,
            covers = covers,
            onNew = { creating = true },
            onChoose = { album ->
                viewModel.add(album.id, fileIds)
                onDismiss()
            },
        )
    }
}

/** The sheet's list; stateless for previews and screenshots. */
@Composable
fun AddToAlbumContent(
    albums: List<Album>,
    covers: AlbumCovers,
    onNew: () -> Unit,
    onChoose: (Album) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxWidth().navigationBarsPadding()) {
        item {
            Text(
                stringResource(R.string.albums_add_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.albums_new)) },
                leadingContent = {
                    Box(
                        Modifier
                            .size(THUMBNAIL)
                            .clip(RoundedCornerShape(THUMBNAIL_CORNER))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.clickable(onClick = onNew),
            )
        }
        items(albums, key = { it.id }) { album ->
            ListItem(
                headlineContent = { Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(albumSubtitle(album), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { AlbumCoverBox(album.cover, covers, modifier = Modifier.size(THUMBNAIL)) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.clickable { onChoose(album) },
            )
        }
    }
}

private val THUMBNAIL = 56.dp
private val THUMBNAIL_CORNER = 12.dp
