/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.AlbumSortOrder

/**
 * Draws an album's cover photo and the avatars of the people it is shared with (SH-1, SH-3); the app provides them
 * (Coil with the account's previews and avatars, SPEC §5.4). Without avatars, people show with their initials.
 */
fun interface AlbumCovers {
    @Composable
    fun Cover(cover: AlbumCover, modifier: Modifier)

    /** The avatar of the user [userId] of the account's server. */
    @Composable
    fun Avatar(userId: String, displayName: String, modifier: Modifier) = InitialsAvatar(displayName, modifier)

    companion object {
        /** No pictures, for previews and tests: the card's background shows. */
        val None = AlbumCovers { _, _ -> }
    }
}

/** What the album cards can do. */
data class AlbumCardActions(
    val onOpen: (Album) -> Unit = {},
    val onNew: () -> Unit = {},
    /** "Edit album": name, location, description (AL-3). */
    val onEdit: (Album) -> Unit = {},
    val onDelete: (Album) -> Unit = {},
    /** Leave an album shared with the user (SH-3). */
    val onLeave: (Album) -> Unit = {},
    val onRetry: () -> Unit = {},
    /** The list's order (AL-1). */
    val onSort: (AlbumSortOrder) -> Unit = {},
)

/** Horizontal padding of the grid the albums are in; full-width rows reach past it. */
val AlbumGridPadding = 12.dp

/**
 * The albums in a lazy grid (SPEC §7.5 AL-1, §6.1 Collections): a header with the order and "New album", then a card
 * per album in that order, or a hint when there is none. Hidden when the server has no Photos albums.
 *
 * @param dropTarget wraps each card, for drops onto it (AL-4, SPEC §7.24; the app provides it)
 */
fun LazyGridScope.albumsSection(
    state: AlbumsUiState,
    covers: AlbumCovers,
    actions: AlbumCardActions,
    selectedId: Long? = null,
    dropTarget: AlbumDropTarget = AlbumDropTarget.None,
) {
    if (!state.available) return
    item(key = "albums-header", span = { GridItemSpan(maxLineSpan) }) {
        AlbumsHeader(state.sortOrder, state.sortChoices, onSort = actions.onSort, onNew = actions.onNew)
    }
    val failure = state.failure
    if (failure != null && state.albums.isEmpty()) {
        item(key = "albums-failed", span = { GridItemSpan(maxLineSpan) }) {
            AlbumsHint(
                stringResource(R.string.albums_failed),
                StateAction(stringResource(R.string.albums_retry), actions.onRetry),
            )
        }
    } else if (state.loaded && state.albums.isEmpty() && !state.refreshing) {
        item(key = "albums-empty", span = { GridItemSpan(maxLineSpan) }) {
            AlbumsHint(stringResource(R.string.albums_empty), null)
        }
    }
    items(state.albums, key = { "album-${it.id}" }) { album ->
        dropTarget.Wrap(album) { AlbumCard(album, covers, actions, selected = album.id == selectedId) }
    }
}

/** Makes an album card a drop target (AL-4); the app provides it (uploads live in another feature). */
fun interface AlbumDropTarget {
    @Composable
    fun Wrap(album: Album, card: @Composable () -> Unit)

    companion object {
        val None = AlbumDropTarget { _, card -> card() }
    }
}

/** A full-width row in the albums grid: reaches past the grid's [AlbumGridPadding], like a list row. */
fun Modifier.fullWidthRow(padding: Dp = AlbumGridPadding): Modifier = layout { measurable, constraints ->
    val extra = padding.roundToPx() * 2
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

@Composable
private fun AlbumsHeader(
    order: AlbumSortOrder,
    choices: List<AlbumSortOrder>,
    onSort: (AlbumSortOrder) -> Unit,
    onNew: () -> Unit,
) {
    Row(
        Modifier.fullWidthRow().padding(start = 16.dp, end = 8.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.albums_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        AlbumSortMenu(order, choices, onSort)
        TextButton(onClick = onNew) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.albums_new))
        }
    }
}

/** "Sort by": Recently changed, Name, Date of photos (AL-1), the current one checked. */
@Composable
fun AlbumSortMenu(order: AlbumSortOrder, choices: List<AlbumSortOrder>, onSort: (AlbumSortOrder) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = stringResource(R.string.albums_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AlbumSortItems(order, choices) {
                open = false
                onSort(it)
            }
        }
    }
}

/** The items of [AlbumSortMenu]. */
@Composable
fun AlbumSortItems(order: AlbumSortOrder, choices: List<AlbumSortOrder>, onSort: (AlbumSortOrder) -> Unit) {
    Text(
        stringResource(R.string.albums_sort),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
    choices.forEach { choice ->
        DropdownMenuItem(
            text = { Text(stringResource(choice.label())) },
            leadingIcon = { RadioButton(selected = choice == order, onClick = null) },
            onClick = { onSort(choice) },
        )
    }
}

private fun AlbumSortOrder.label() = when (this) {
    AlbumSortOrder.RECENT -> R.string.albums_sort_recent
    AlbumSortOrder.NAME -> R.string.albums_sort_name
    AlbumSortOrder.DATE -> R.string.albums_sort_date
}

@Composable
private fun AlbumsHint(text: String, action: StateAction?) {
    Column(Modifier.fullWidthRow().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let { TextButton(onClick = it.onClick) { Text(it.label) } }
    }
}

/** A cover with the album's name, count and dates; long press (or TalkBack's actions) to edit or delete. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumCard(
    album: Album,
    covers: AlbumCovers,
    actions: AlbumCardActions,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    // A shared album can only be left (SH-3); an own one edited or deleted.
    val menuEntries = if (album.sharedWithMe) {
        listOf(stringResource(R.string.albums_leave) to { actions.onLeave(album) })
    } else {
        listOf(
            stringResource(R.string.albums_edit) to { actions.onEdit(album) },
            stringResource(R.string.albums_delete) to { actions.onDelete(album) },
        )
    }
    val subtitle = albumSubtitle(album)
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CARD_CORNER))
                .combinedClickable(onClick = { actions.onOpen(album) }, onLongClick = { menu = true })
                .semantics {
                    this.selected = selected
                    customActions = menuEntries.map { (label, action) ->
                        CustomAccessibilityAction(label) { action().let { true } }
                    }
                }
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box {
                AlbumCoverBox(album.cover, covers, selected, offline = album.availableOffline)
                // Who shared it, or who it is shared with (SH-1, SH-3).
                AlbumPeople(album, covers, Modifier.align(Alignment.BottomStart).padding(6.dp))
            }
            Text(
                album.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            menuEntries.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    menu = false
                    action()
                })
            }
        }
    }
}

/** The cover, or an album glyph for an empty album; ringed when the album is open next to the list. */
@Composable
fun AlbumCoverBox(
    cover: AlbumCover?,
    covers: AlbumCovers,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
) {
    val shape = RoundedCornerShape(COVER_CORNER)
    val ring = if (selected) {
        Modifier.border(SELECTED_RING, MaterialTheme.colorScheme.primary, shape)
    } else {
        Modifier
    }
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(ring),
        contentAlignment = Alignment.Center,
    ) {
        if (cover == null) {
            Icon(
                Icons.Outlined.PhotoAlbum,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EMPTY_ICON),
            )
        } else {
            covers.Cover(cover, Modifier.fillMaxSize())
        }
        // Available offline (AL-8, SPEC §7.19), as on the grid's tiles.
        if (offline) {
            Icon(
                Icons.Filled.OfflinePin,
                contentDescription = stringResource(R.string.albums_offline),
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(OFFLINE_ICON),
            )
        }
    }
}

/**
 * "12 items · Mar – Jun 2025", or "Waiting to sync" while a change has not reached the server; for an album shared
 * with the user its owner first, "Bob · 12 items" (SH-3).
 */
@Composable
fun albumSubtitle(album: Album): String {
    val count = pluralStringResource(R.plurals.albums_items, album.itemCount, album.itemCount)
    album.owner?.let { owner ->
        return stringResource(R.string.albums_shared_subtitle, owner.displayName, count)
    }
    if (!album.synced) {
        return stringResource(
            R.string.albums_subtitle,
            count,
            stringResource(R.string.albums_not_synced),
        )
    }
    val context = LocalContext.current
    val dates = remember(album.dateStart, album.dateEnd) { dateRange(context, album.dateStart, album.dateEnd) }
    return if (dates == null) count else stringResource(R.string.albums_subtitle, count, dates)
}

/** The months of the album's photos, in the device's language and time zone. */
internal fun dateRange(context: Context, start: Long?, end: Long?): String? {
    val from = start ?: end ?: return null
    val to = end ?: from
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_ABBREV_MONTH or
        DateUtils.FORMAT_SHOW_YEAR
    return DateUtils.formatDateRange(context, from * MILLIS, to * MILLIS, flags)
}

private const val MILLIS = 1000L
private val CARD_CORNER = 16.dp
private val COVER_CORNER = 12.dp
private val SELECTED_RING = 3.dp
private val EMPTY_ICON = 40.dp
private val OFFLINE_ICON = 18.dp
