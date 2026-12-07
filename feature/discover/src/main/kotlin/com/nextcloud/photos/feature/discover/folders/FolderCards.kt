/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.folders

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.feature.discover.R

/** Pictures of the folder mosaics; the app draws them with the account's previews. */
fun interface FolderImages {
    @Composable
    fun Preview(preview: FolderPreview, modifier: Modifier)

    companion object {
        /** No pictures, for previews and tests: the tile's background shows. */
        val None = FolderImages { _, _ -> }
    }
}

/** Makes a folder card a drop target (FS-1, SPEC §7.24); the app provides it (uploads live in another feature). */
fun interface FolderDropTarget {
    @Composable
    fun Wrap(folder: Folder, card: @Composable () -> Unit)

    companion object {
        val None = FolderDropTarget { _, card -> card() }
    }
}

/** The title of a folder: its name, or the view's own for its root. */
@Composable
fun folderTitle(view: FolderView, path: String, name: String? = null): String = when {
    path != FolderPaths.ROOT -> name?.ifEmpty { null } ?: FolderPaths.name(path)
    view == FolderView.SHARED -> stringResource(R.string.folders_shared_title)
    else -> stringResource(R.string.folders_title)
}

/**
 * A folder as a card (FS-1, FS-2): a mosaic of up to four of its photos (one when it has fewer), the name and, for a
 * received share or a group folder, who shared it. [compact] for the strip above a folder's photos.
 */
@Composable
fun FolderCard(
    folder: Folder,
    images: FolderImages,
    onOpen: (Folder) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    selected: Boolean = false,
) {
    val description = stringResource(R.string.folders_folder_description, folder.name)
    val detail = folderDetail(folder)
    Column(
        modifier
            .clip(RoundedCornerShape(CORNER))
            .clickable(onClickLabel = null) { onOpen(folder) }
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(description, detail).joinToString()
                role = Role.Button
                this.selected = selected
            }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        FolderMosaic(folder, images, selected)
        Text(
            folder.name,
            style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
            maxLines = if (compact) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (!compact && detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "Shared by Bob" or "Group folder" for a folder others share with the user. */
@Composable
private fun folderDetail(folder: Folder): String? = when {
    folder.isGroupFolder -> stringResource(R.string.folders_group_folder)

    folder.isSharedWithUser && folder.ownerName != null -> stringResource(
        R.string.folders_shared_by,
        folder.ownerName!!,
    )

    else -> null
}

/** Up to four photos, or a folder glyph while there are none; ringed when the folder is open next to the list. */
@Composable
private fun FolderMosaic(folder: Folder, images: FolderImages, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .then(if (selected) Modifier.border(RING, colors.primary, shape) else Modifier),
    ) {
        val previews = folder.previews
        when {
            previews.isEmpty() -> Icon(
                if (folder.isSharedWithUser) Icons.Outlined.FolderShared else Icons.Outlined.Folder,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(GLYPH),
            )

            previews.size < MOSAIC -> images.Preview(previews.first(), Modifier.fillMaxSize())

            else -> Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                previews.take(MOSAIC).chunked(2).forEach { row ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        row.forEach { images.Preview(it, Modifier.weight(1f).fillMaxSize()) }
                    }
                }
            }
        }
        if (folder.isSharedWithUser && previews.isNotEmpty()) {
            Icon(
                if (folder.isGroupFolder) Icons.Outlined.Groups else Icons.Outlined.FolderShared,
                contentDescription = null,
                tint = colors.onSecondaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(colors.secondaryContainer, RoundedCornerShape(BADGE_CORNER))
                    .padding(4.dp)
                    .size(BADGE),
            )
        }
    }
}

/**
 * A folder without photos of its own: its subfolders as large cards (FS-1, FS-2), or what this view holds when it is
 * empty.
 */
@Composable
fun FolderGrid(
    state: FoldersUiState,
    images: FolderImages,
    onOpen: (Folder) -> Unit,
    modifier: Modifier = Modifier,
    dropTarget: FolderDropTarget = FolderDropTarget.None,
) {
    if (state.subfolders.isEmpty()) {
        val shared = state.view == FolderView.SHARED && state.isRoot
        StateMessage(
            icon = if (shared) Icons.Outlined.FolderShared else Icons.Outlined.Folder,
            title = stringResource(if (shared) R.string.folders_shared_empty_title else R.string.folders_empty_title),
            message = stringResource(
                if (shared) R.string.folders_shared_empty_message else R.string.folders_empty_message,
            ),
            modifier = modifier,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_MIN),
        contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(state.subfolders, key = { it.path }) { folder ->
            dropTarget.Wrap(folder) { FolderCard(folder, images, onOpen) }
        }
    }
}

/** The subfolders in one row above a folder's photos (FS-1); nothing when there are none. */
@Composable
fun FolderStrip(
    folders: List<Folder>,
    images: FolderImages,
    onOpen: (Folder) -> Unit,
    modifier: Modifier = Modifier,
    dropTarget: FolderDropTarget = FolderDropTarget.None,
) {
    if (folders.isEmpty()) return
    val description = stringResource(R.string.folders_subfolders)
    Column(modifier) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = GRID_PADDING, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.semantics { contentDescription = description },
        ) {
            items(folders, key = { it.path }) { folder ->
                dropTarget.Wrap(folder) {
                    FolderCard(folder, images, onOpen, Modifier.width(STRIP_CARD), compact = true)
                }
            }
        }
        HorizontalDivider()
    }
}

/**
 * Where the open folder is (FS-1, FS-2): the view's root, then each folder down to it; a part opens its folder
 * ([onOpen] with its path). The last part is the open folder.
 */
@Composable
fun FolderBreadcrumb(view: FolderView, path: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val trail = FolderPaths.trail(path)
    if (trail.size < 2) return
    val description = stringResource(R.string.folders_breadcrumb)
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState(Int.MAX_VALUE))
            .padding(horizontal = 4.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        trail.forEachIndexed { index, part ->
            val last = index == trail.lastIndex
            if (index > 0) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            TextButton(onClick = { onOpen(part) }, enabled = !last, contentPadding = CRUMB_PADDING) {
                Text(
                    folderTitle(view, part),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

private val CORNER = 12.dp
private val BADGE_CORNER = 8.dp
private val RING = 3.dp
private val GAP = 2.dp
private val GLYPH = 48.dp
private val BADGE = 16.dp
private val CARD_MIN = 150.dp
private val STRIP_CARD: Dp = 104.dp
private val GRID_PADDING = 12.dp
private val CRUMB_PADDING = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
private const val MOSAIC = 4
