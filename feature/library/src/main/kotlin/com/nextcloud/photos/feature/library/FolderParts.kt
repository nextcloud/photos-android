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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.TimelineFilter

/** The header of a folder or an album above [content], if this is one. */
@Composable
internal fun WithHeader(
    state: LibraryUiState,
    folderSlots: FolderSlots,
    albumHeader: @Composable (Album) -> Unit,
    timelineHeader: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    when {
        state.folderSource != null -> WithFolderHeader(state, folderSlots, content)

        // A memory's cover above its photos (ME-4); it scrolls away with them.
        state.memoryId != null -> if (state.items.isNotEmpty()) {
            CollapsingHeader(header = folderSlots.header, content = content)
        } else {
            content()
        }

        state.album != null -> WithAlbumHeader(state.album, albumHeader, content)

        // The Library's memories (TL-3): above "All", not with a filter.
        state.filter == TimelineFilter.ALL && !state.picking && !state.archive -> CollapsingHeader(
            header = timelineHeader,
            content = content,
        )

        else -> content()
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

/** Under a tag's name (TG-3): how many photos have it, or that the device is offline or the photos load. */
@Composable
internal fun TagLine(state: LibraryUiState) {
    val text = when {
        !state.online -> stringResource(R.string.library_offline)
        state.sync.running -> stringResource(R.string.library_folder_loading)
        state.loaded -> pluralStringResource(R.plurals.library_album_items, state.photoCount, state.photoCount)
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

/** In a person's grid (PE-3): "Not this person" and "Move to another person…"; "Assign to person…" (PE-4). */
internal fun personEntries(actions: SelectionActions): List<Pair<Int, () -> Unit>> = buildList {
    actions.onNotThisPerson?.let { add(R.string.library_not_this_person to it) }
    val move = if (actions.assignsToPerson) R.string.library_assign_to_person else R.string.library_move_to_person
    actions.onMoveToPerson?.let { add(move to it) }
}

/**
 * "Tags…" and, in a tag's grid, "Remove tag", on the user's own files (SPEC §7.10); the sheet tells what can't
 * change.
 */
internal fun tagEntries(
    state: LibraryUiState,
    actions: SelectionActions,
    selectedPhotos: List<GridItem.Photo>,
): List<Pair<Int, () -> Unit>> = buildList {
    if (selectedPhotos.none { it.entry.isInOwnFiles }) return@buildList
    actions.onEditTags?.let { add(R.string.library_tags to it) }
    actions.onRemoveFromTag?.takeIf { state.tag?.editable == true }?.let { add(R.string.library_remove_tag to it) }
}
