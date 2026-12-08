/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.folders.FolderBreadcrumb
import com.nextcloud.photos.feature.discover.folders.FolderDropTarget
import com.nextcloud.photos.feature.discover.folders.FolderEvent
import com.nextcloud.photos.feature.discover.folders.FolderGrid
import com.nextcloud.photos.feature.discover.folders.FolderImages
import com.nextcloud.photos.feature.discover.folders.FolderStrip
import com.nextcloud.photos.feature.discover.folders.FoldersViewModel
import com.nextcloud.photos.feature.discover.folders.folderTitle
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.FolderSource
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.upload.FolderCardDropTarget
import com.nextcloud.photos.feature.upload.UploadDropTarget
import com.nextcloud.photos.feature.upload.UploadViewModel
import com.nextcloud.photos.feature.upload.rememberUploadToFolder

/**
 * A folder of the Folders or "Shared with you" view (SPEC §7.11, FS-1, FS-2): the breadcrumb and the subfolders above
 * its own photos in the library's grid (selection, viewer, share, offline, add to album come with it), or the
 * subfolders as large cards when it has no photos. With [uploads], files can be uploaded into it from the top bar or
 * dropped onto it or onto a subfolder (SPEC §7.17, §7.24); [onShareFolder] opens "Share via Nextcloud" for it (SH-7).
 * An own folder outside the timeline folders can be shown in the Library (FS-3, TL-7). Opened by "Show in folder"
 * (FS-3), the photo it was opened for is scrolled to and marked ([OpenCollection.Folder.highlight]).
 */
@Composable
fun FolderDetail(
    open: OpenCollection.Folder,
    images: TileImageLoader,
    folderImages: FolderImages,
    onOpenPhoto: (fileId: Long) -> Unit,
    onOpen: (OpenCollection) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    onShareViaNextcloud: ((fileId: Long) -> Unit)?,
    onShareFolder: ((fileId: Long, name: String) -> Unit)?,
    uploads: UploadViewModel?,
    onEditTags: ((List<Long>) -> Unit)? = null,
    viewModel: FoldersViewModel = hiltViewModel(),
) {
    LaunchedEffect(open) { viewModel.setFolder(open.view, open.path) }
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.event.collect { event ->
            val text = when (event) {
                FolderEvent.SHOWN_IN_LIBRARY -> R.string.folders_shown_in_library
                FolderEvent.SHOW_IN_LIBRARY_FAILED -> R.string.folders_show_in_library_failed
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val title = folderTitle(open.view, open.path, state.folder?.name)
    val openFolder = { folder: Folder -> onOpen(OpenCollection.Folder(open.view, folder.path)) }
    val openPath = { path: String -> onOpen(OpenCollection.Folder(open.view, path)) }
    val uploadToFolder = uploads?.let { rememberUploadToFolder(it) }
    val drops = remember(uploads) {
        uploads?.let { viewModel ->
            FolderDropTarget { folder, card ->
                if (folder.canUpload) FolderCardDropTarget(folder.path, viewModel, content = card) else card()
            }
        } ?: FolderDropTarget.None
    }
    val breadcrumb = @Composable { FolderBreadcrumb(open.view, open.path, onOpen = openPath) }
    val slots = FolderSlots(
        title = title,
        actions = {
            if (uploadToFolder != null && state.canUpload) {
                IconButton(onClick = { uploadToFolder(open.path) }) {
                    Icon(Icons.Outlined.DriveFolderUpload, stringResource(R.string.folders_upload))
                }
            }
            val fileId = state.folder?.fileId
            if (onShareFolder != null && state.canShare && fileId != null) {
                IconButton(onClick = { onShareFolder(fileId, title) }) {
                    Icon(Icons.Outlined.PersonAdd, stringResource(R.string.folders_share))
                }
            }
            if (state.canShowInLibrary) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.folders_more))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.folders_show_in_library)) },
                            onClick = {
                                menu = false
                                viewModel.showInLibrary()
                            },
                        )
                    }
                }
            }
        },
        header = {
            Column {
                breadcrumb()
                FolderStrip(state.subfolders, folderImages, openFolder, dropTarget = drops)
            }
        },
        breadcrumb = breadcrumb,
        empty = { FolderGrid(state, folderImages, openFolder, dropTarget = drops) },
        highlight = open.highlight,
    )
    val grid = @Composable {
        LibraryRoute(
            images = images,
            onOpenPhoto = onOpenPhoto,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            folder = FolderSource(open.view, open.path),
            folderSlots = slots,
            onEditTags = onEditTags,
        )
    }
    if (uploads == null) {
        grid()
    } else {
        // Dropped files go into the folder; where nothing can be added (the root of "Shared with you", read-only
        // shares) into the upload folder, as on the rest of the app.
        UploadDropTarget(folder = open.path.takeIf { state.canUpload }, viewModel = uploads, content = grid)
    }
}
