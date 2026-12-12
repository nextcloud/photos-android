/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.SavedSearch
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.feature.albums.AlbumCardActions
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.albums.AlbumDropTarget
import com.nextcloud.photos.feature.albums.AlbumGridPadding
import com.nextcloud.photos.feature.albums.AlbumsUiState
import com.nextcloud.photos.feature.albums.SectionTitle
import com.nextcloud.photos.feature.albums.albumsSection
import com.nextcloud.photos.feature.albums.fullWidthRow
import com.nextcloud.photos.feature.albums.sharedAlbumsSection
import com.nextcloud.photos.feature.discover.cleanup.CleanUpIcon

/**
 * The Collections tab (SPEC §6.1): the collections that come from the library itself, then the albums (AL-1); "Shared"
 * with the folders shared with the user (FS-2) and the albums shared with them (SH-3) as cards; and the utilities with
 * the Folders view (FS-1), Tags (TG-1, [tags]), Clean up (§7.15), the archive and Recently deleted. Folders need the
 * Photos app on the server ([folders]), Tags its system tags, People (PE-2, [people]) the Recognize app.
 * People, places, shared and utilities are added with their milestones (a missing feature is hidden, not disabled).
 *
 * @param selected the collection open next to the list (list-detail), highlighted
 */
@Suppress("CyclomaticComplexMethod") // each optional collection (people, tags, folders…) is one branch
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionsScreen(
    onOpen: (OpenCollection) -> Unit,
    modifier: Modifier = Modifier,
    online: Boolean = true,
    actions: @Composable () -> Unit = {},
    selected: OpenCollection? = null,
    albums: AlbumsUiState = AlbumsUiState(),
    covers: AlbumCovers = AlbumCovers.None,
    albumActions: AlbumCardActions = AlbumCardActions(),
    albumDrops: AlbumDropTarget = AlbumDropTarget.None,
    folders: Boolean = false,
    trashbin: Boolean = false,
    tags: Boolean = false,
    people: Boolean = false,
    /** "New in shared albums" (SH-9), with its own state; nothing in previews and tests. */
    albumActivity: (@Composable () -> Unit)? = null,
    /** "Open public link" (SH-6); null: not offered. */
    onOpenPublicLink: (() -> Unit)? = null,
) {
    val rows = listOf(
        Row(TimelineFilter.FAVORITES, R.string.collection_favorites, Icons.Outlined.FavoriteBorder),
        Row(TimelineFilter.PHOTOS, R.string.collection_photos, Icons.Outlined.Image),
        Row(TimelineFilter.VIDEOS, R.string.collection_videos, Icons.Outlined.Videocam),
    )
    val fullWidth: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope) -> GridItemSpan =
        { GridItemSpan(it.maxLineSpan) }
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_collections)) }, actions = { actions() }) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = albums.refreshing && albums.available,
            onRefresh = albumActions.onRetry,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(ALBUM_CARD_MIN),
                contentPadding = PaddingValues(start = AlbumGridPadding, end = AlbumGridPadding, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!online) item(span = fullWidth) { OfflineBanner(Modifier.fullWidthRow()) }
                items(rows.take(1), key = { it.filter.name }, span = { fullWidth(this) }) { row ->
                    FilterRow(row, selected, onOpen)
                }
                // Memories (SPEC §7.12), right after Favourites as on iOS.
                item(key = "memories", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_memories,
                        icon = Icons.Outlined.AutoAwesome,
                        selected = selected == OpenCollection.Memories || selected is OpenCollection.Memory,
                        onClick = { onOpen(OpenCollection.Memories) },
                    )
                }
                // People (PE-2) where the server has Recognize, after Memories as on iOS.
                if (people) {
                    item(key = "people", span = fullWidth) {
                        CollectionRow(
                            label = R.string.collections_people,
                            icon = Icons.Outlined.People,
                            selected = selected == OpenCollection.People || selected is OpenCollection.Person,
                            onClick = { onOpen(OpenCollection.People) },
                        )
                    }
                }
                // Places (SPEC §7.8): the map works on every server (GPS of the index), the list needs the Photos app.
                item(key = "places", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_places,
                        icon = Icons.Outlined.Place,
                        selected = selected == OpenCollection.Places || selected is OpenCollection.MapPhotos,
                        onClick = { onOpen(OpenCollection.Places) },
                    )
                }
                // Smart albums (SR-5): saved searches, shared with the user's other devices.
                item(key = "smart-albums", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_smart_albums,
                        icon = Icons.Outlined.SavedSearch,
                        selected = selected == OpenCollection.SmartAlbums || selected is OpenCollection.SmartAlbum,
                        onClick = { onOpen(OpenCollection.SmartAlbums) },
                    )
                }
                items(rows.drop(1), key = { it.filter.name }, span = { fullWidth(this) }) { row ->
                    FilterRow(row, selected, onOpen)
                }
                val cardActions = albumActions.copy(onOpen = { onOpen(OpenCollection.Album(it.id)) })
                val selectedId = (selected as? OpenCollection.Album)?.id
                albumsSection(
                    state = albums,
                    covers = covers,
                    actions = cardActions,
                    selectedId = selectedId,
                    dropTarget = albumDrops,
                )
                val sharedAlbums = albums.available && albums.shared.isNotEmpty()
                if (folders) {
                    // "Shared": the folders others share with the user (FS-2), then the albums (SH-3).
                    if (sharedAlbums) {
                        item(key = "shared-header", span = fullWidth) {
                            SectionTitle(stringResource(R.string.collections_shared))
                        }
                    }
                    item(key = "shared-with-you", span = fullWidth) {
                        // Without shared albums, the row is the section.
                        if (!sharedAlbums) SectionTitle(stringResource(R.string.collections_shared))
                        val open = OpenCollection.Folder(FolderView.SHARED)
                        CollectionRow(
                            label = R.string.collections_shared_with_you,
                            icon = Icons.Outlined.FolderShared,
                            selected = (selected as? OpenCollection.Folder)?.view == FolderView.SHARED,
                            onClick = { onOpen(open) },
                        )
                    }
                }
                // What is new in shared albums (SH-9): a row while something is.
                albumActivity?.let { row -> item(key = "album-activity", span = fullWidth) { row() } }
                // Albums other users shared with the user (SH-3); own photos can be dropped onto them too.

                sharedAlbumsSection(
                    state = albums,
                    covers = covers,
                    actions = cardActions,
                    selectedId = selectedId,
                    dropTarget = albumDrops,
                    header = !folders,
                )
                // A public album's link (SH-6), from any server and without an account.
                if (onOpenPublicLink != null) {
                    item(key = "open-public-link", span = fullWidth) {
                        if (!folders && !sharedAlbums) SectionTitle(stringResource(R.string.collections_shared))
                        CollectionRow(
                            label = R.string.collections_open_public_link,
                            icon = Icons.Outlined.Link,
                            selected = false,
                            onClick = onOpenPublicLink,
                        )
                    }
                }
                // Utilities: Folders (FS-1, with the Photos app), the archive (SPEC §7.13, plain WebDAV, every server)
                // and the trash bin (§7.14).
                item(key = "utilities-header", span = fullWidth) {
                    SectionTitle(stringResource(R.string.collections_utilities))
                }
                if (folders) {
                    item(key = "folders", span = fullWidth) {
                        CollectionRow(
                            label = R.string.collections_folders,
                            icon = Icons.Outlined.Folder,
                            selected = (selected as? OpenCollection.Folder)?.view == FolderView.FOLDERS,
                            onClick = { onOpen(OpenCollection.Folder(FolderView.FOLDERS)) },
                        )
                    }
                }
                // Tags (TG-1) where the server has system tags.
                if (tags) {
                    item(key = "tags", span = fullWidth) {
                        CollectionRow(
                            label = R.string.collections_tags,
                            icon = Icons.AutoMirrored.Outlined.Label,
                            selected = selected == OpenCollection.Tags || selected is OpenCollection.Tag,
                            onClick = { onOpen(OpenCollection.Tags) },
                        )
                    }
                }
                // Clean up (SPEC §7.15) from the index: every server.
                item(key = "clean-up", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_clean_up,
                        icon = CleanUpIcon,
                        selected = selected == OpenCollection.CleanUp || selected is OpenCollection.CleanUpPart,
                        onClick = { onOpen(OpenCollection.CleanUp) },
                    )
                }
                // Insights (SPEC §7.8) from the index's camera data: every server.
                item(key = "insights", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_insights,
                        icon = Icons.Outlined.Insights,
                        selected = selected == OpenCollection.Insights || selected is OpenCollection.InsightsPhotos,
                        onClick = { onOpen(OpenCollection.Insights) },
                    )
                }
                // The stickers made in the app (SPEC §8), on this device.
                item(key = "stickers", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_stickers,
                        icon = Icons.Outlined.EmojiEmotions,
                        selected = selected == OpenCollection.Stickers,
                        onClick = { onOpen(OpenCollection.Stickers) },
                    )
                }
                item(key = "archive", span = fullWidth) {
                    CollectionRow(
                        label = R.string.collections_archive,
                        icon = Icons.Outlined.Archive,
                        selected = selected == OpenCollection.Archive,
                        onClick = { onOpen(OpenCollection.Archive) },
                    )
                }
                if (trashbin) {
                    item(key = "recently-deleted", span = fullWidth) {
                        CollectionRow(
                            label = R.string.collections_recently_deleted,
                            icon = Icons.Outlined.DeleteOutline,
                            selected = selected == OpenCollection.RecentlyDeleted,
                            onClick = { onOpen(OpenCollection.RecentlyDeleted) },
                        )
                    }
                }
            }
        }
    }
}

private data class Row(val filter: TimelineFilter, val label: Int, val icon: ImageVector)

/** Favourites, Photos or Videos, tinted while it is open next to the list. */
@Composable
private fun FilterRow(row: Row, selected: OpenCollection?, onOpen: (OpenCollection) -> Unit) {
    val open = OpenCollection.Filter(row.filter)
    ListItem(
        headlineContent = { Text(stringResource(row.label)) },
        leadingContent = { Icon(row.icon, contentDescription = null) },
        colors = if (open == selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        modifier = Modifier.fullWidthRow().clickable { onOpen(open) },
    )
}

/** A collection as a full-width row, tinted while it is open next to the list. */
@Composable
private fun CollectionRow(label: Int, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = if (selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        modifier = Modifier.fullWidthRow().clickable(onClick = onClick),
    )
}

private val ALBUM_CARD_MIN = 150.dp

@ThemePreviews
@Composable
private fun CollectionsPreview() {
    val albums = listOf(
        Album(1, "Lisbon 2025", itemCount = 42, dateStart = 1_735_700_000, dateEnd = 1_738_300_000),
        Album(2, "Empty", synced = false),
    )
    PhotosTheme {
        CollectionsScreen(
            onOpen = {},
            albums = AlbumsUiState(available = true, albums = albums, loaded = true),
            folders = true,
            trashbin = true,
            tags = true,
        )
    }
}
