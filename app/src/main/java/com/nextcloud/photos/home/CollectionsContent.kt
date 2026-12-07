/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.feature.albums.AlbumCardActions
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.albums.AlbumDialog
import com.nextcloud.photos.feature.albums.AlbumDialogHost
import com.nextcloud.photos.feature.albums.AlbumHeader
import com.nextcloud.photos.feature.albums.AlbumMenu
import com.nextcloud.photos.feature.albums.AlbumsViewModel
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.upload.UploadDropTarget
import com.nextcloud.photos.feature.upload.UploadViewModel

/** The Collections list with the account's albums (AL-1, AL-3): sorted, new album, edit and delete from a card. */
@Composable
fun CollectionsList(
    onOpen: (OpenCollection) -> Unit,
    online: Boolean,
    actions: @Composable () -> Unit,
    selected: OpenCollection?,
    covers: AlbumCovers,
    viewModel: AlbumsViewModel = hiltViewModel(),
) {
    val albums by viewModel.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<AlbumDialog?>(null) }
    CollectionsScreen(
        onOpen = onOpen,
        online = online,
        actions = actions,
        selected = selected,
        albums = albums,
        covers = covers,
        albumActions = AlbumCardActions(
            onNew = { dialog = AlbumDialog.Create },
            onEdit = { dialog = AlbumDialog.Edit(it) },
            onDelete = { dialog = AlbumDialog.Delete(it) },
            onRetry = { viewModel.refresh() },
            onSort = viewModel::setSortOrder,
        ),
    )
    AlbumDialogHost(
        dialog = dialog,
        onDismiss = { dialog = null },
        // A new album opens, ready for photos.
        onCreated = { onOpen(OpenCollection.Album(it)) },
        viewModel = viewModel,
    )
}

/**
 * A collection's or an album's photos next to or instead of the list (SPEC §6.1, AL-2). Photos and videos dropped onto
 * an album are uploaded into it, this app's own photos added to it (SPEC §7.24), when [drops] is given.
 */
@Composable
fun CollectionDetail(
    open: OpenCollection,
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long, albumId: Long?) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    drops: AlbumDrops? = null,
    covers: AlbumCovers = AlbumCovers.None,
) {
    when (open) {
        is OpenCollection.Filter -> LibraryRoute(
            images = images,
            onOpenPhoto = { onOpenPhoto(it, null) },
            fixedFilter = open.filter,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
        )

        is OpenCollection.Album -> {
            val albums: AlbumsViewModel = hiltViewModel()
            val album = @Composable {
                LibraryRoute(
                    images = images,
                    onOpenPhoto = { onOpenPhoto(it, open.id) },
                    onBack = onBack,
                    onLogIn = onLogIn,
                    album = open.id,
                    albumActions = { AlbumMenu(open.id, onDeleted = onBack) },
                    onAddToAlbum = onAddToAlbum,
                    albumHeader = { AlbumHeader(it, covers, albums) },
                    onUseAsCover = albums::setCover,
                )
            }
            if (drops == null) {
                album()
            } else {
                UploadDropTarget(
                    albumId = open.id,
                    onOwnPhotos = { ids -> drops.onAddOwn(open.id, ids) },
                    viewModel = drops.uploads,
                    content = album,
                )
            }
        }
    }
}

/** Drops onto an album (SPEC §7.24): files are uploaded by [uploads], this app's own photos added by [onAddOwn]. */
class AlbumDrops(val uploads: UploadViewModel, val onAddOwn: (albumId: Long, fileIds: List<Long>) -> Unit)
