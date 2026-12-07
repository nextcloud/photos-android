/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.nextcloud.photos.core.model.Album

/** The header of a folder or an album above [content], if this is one. */
@Composable
internal fun WithHeader(
    state: LibraryUiState,
    folderSlots: FolderSlots,
    albumHeader: @Composable (Album) -> Unit,
    content: @Composable () -> Unit,
) {
    if (state.folderSource != null) {
        WithFolderHeader(state, folderSlots, content)
    } else {
        WithAlbumHeader(state.album, albumHeader, content)
    }
}

/**
 * A folder's header above [content] (FS-1, FS-2): with photos, the breadcrumb and subfolders scroll away with them;
 * without, the folder's own content is its subfolders, which fill the screen under the breadcrumb.
 */
@Composable
private fun WithFolderHeader(state: LibraryUiState, slots: FolderSlots, content: @Composable () -> Unit) {
    if (state.items.isNotEmpty()) {
        CollapsingHeader(header = slots.header, content = content)
    } else {
        Column {
            slots.breadcrumb()
            content()
        }
    }
}

/** Under a folder's name: who shared it with the user, or that the device is offline (FS-2). */
@Composable
internal fun FolderLine(state: LibraryUiState) {
    val owner = state.folder?.takeIf { it.isSharedWithUser }?.ownerName
    val text = when {
        !state.online -> stringResource(R.string.library_offline)
        state.sync.running -> stringResource(R.string.library_folder_loading)
        owner != null -> stringResource(R.string.library_folder_shared_by, owner)
        else -> return
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
