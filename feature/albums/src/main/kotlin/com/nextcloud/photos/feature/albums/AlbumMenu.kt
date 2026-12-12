/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.GuestModeStartDialog
import com.nextcloud.photos.core.ui.GuestModeViewModel
import com.nextcloud.photos.core.ui.LocalCollageLauncher
import com.nextcloud.photos.core.ui.LocalWallpaperRotation
import com.nextcloud.photos.core.ui.WallpaperRotationControl
import com.nextcloud.photos.core.ui.WallpaperRotationDialog
import kotlinx.coroutines.flow.flowOf
import com.nextcloud.photos.core.ui.R as CoreUiR

/**
 * The open album's top bar actions: "Share album" (SH-1, SH-2) when the server shares albums, and the menu: edit
 * (AL-3), the order of its photos (AL-2), back to the automatic cover after one was chosen (AL-7), available offline
 * (AL-8), add to home screen (SPEC §7.23), delete; after a delete the album closes ([onDeleted]). An album shared
 * with the user (SH-3) has only the order, available offline, add to home screen and "Leave album".
 */
@Composable
fun AlbumMenu(
    albumId: Long,
    onDeleted: () -> Unit,
    viewModel: AlbumsViewModel = hiltViewModel(),
    guest: GuestModeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wallpaper = LocalWallpaperRotation.current
    val rotation by remember(wallpaper) { wallpaper?.config ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    var chooseWallpaper by rememberSaveable { mutableStateOf(false) }
    val album = state.album(albumId) ?: return
    val own = !album.sharedWithMe
    var open by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<AlbumDialog?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var filters by rememberSaveable { mutableStateOf(false) }
    if (state.sharingAvailable && own) {
        IconButton(onClick = { sharing = true }) {
            Icon(Icons.Outlined.PersonAdd, contentDescription = stringResource(R.string.albums_share))
        }
    }
    if (sharing) AlbumShareSheet(albumId, onDismiss = { sharing = false })
    FiltersSheet(filters, albumId) { filters = false }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.albums_menu))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (own) {
                DropdownMenuItem(text = { Text(stringResource(R.string.albums_edit)) }, onClick = {
                    open = false
                    dialog = AlbumDialog.Edit(album)
                })
            }
            // Photos the server adds by dates, places or words (AL-6), own albums only.
            FiltersItem(own, onClose = { open = false }) { filters = true }
            CollageItem(album, onClose = { open = false })
            // Only this album's photos for a guest, until the owner ends it (SPEC §8).
            GuestItem(album, onClose = { open = false }) { guest.prepareAlbum(album.id) }
            AlbumPhotoOrderItems(state.photoOrder) {
                open = false
                viewModel.setPhotoOrder(it)
            }
            if (own && album.coverChosen) {
                DropdownMenuItem(text = { Text(stringResource(R.string.albums_reset_cover)) }, onClick = {
                    open = false
                    viewModel.setCover(album.id, null)
                })
            }
            DropdownMenuItem(text = {
                Text(stringResource(if (own) R.string.albums_delete else R.string.albums_leave))
            }, onClick = {
                open = false
                dialog = if (own) AlbumDialog.Delete(album) else AlbumDialog.Leave(album)
            })
            // AL-8: its photos stay on the device and follow the album (SPEC §7.19).
            val offlineLabel =
                if (album.availableOffline) R.string.albums_remove_offline else R.string.albums_make_offline
            DropdownMenuItem(text = { Text(stringResource(offlineLabel)) }, onClick = {
                open = false
                viewModel.setOffline(album.id, keep = !album.availableOffline)
            })
            // The wallpaper changes every day to another photo of the album (SPEC §7.22).
            WallpaperItems(album, rotation?.albumId == album.id, wallpaper, onClose = { open = false }) {
                chooseWallpaper = true
            }
            // A shortcut on the home screen that opens the album (SPEC §7.23), where the launcher can pin one.
            if (viewModel.canPinShortcut) {
                DropdownMenuItem(text = { Text(stringResource(R.string.albums_add_to_home_screen)) }, onClick = {
                    open = false
                    viewModel.pinShortcut(album.id)
                })
            }
        }
    }
    AlbumDialogHost(dialog, onDismiss = { dialog = null }, onDeleted = { onDeleted() }, viewModel = viewModel)
    GuestModeStartDialog(guest)
    if (chooseWallpaper) {
        WallpaperRotationDialog(
            albumName = album.name,
            onStart = { target ->
                chooseWallpaper = false
                wallpaper?.start(album.id, album.name, target)
            },
            onDismiss = { chooseWallpaper = false },
        )
    }
}

/** "Photo order": Oldest first (the default) or Newest first (AL-2), the current one checked. */
@Composable
fun AlbumPhotoOrderItems(order: AlbumPhotosSortOrder, onOrder: (AlbumPhotosSortOrder) -> Unit) {
    HorizontalDivider()
    Text(
        stringResource(R.string.albums_photo_order),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
    AlbumPhotosSortOrder.entries.forEach { choice ->
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (choice ==
                            AlbumPhotosSortOrder.OLDEST
                        ) {
                            R.string.albums_oldest_first
                        } else {
                            R.string.albums_newest_first
                        },
                    ),
                )
            },
            leadingIcon = { RadioButton(selected = choice == order, onClick = null) },
            onClick = { onOrder(choice) },
        )
    }
    HorizontalDivider()
}

/** "Change wallpaper daily…" or, for the album the wallpaper comes from, "Stop changing wallpaper". */
@Composable
private fun WallpaperItems(
    album: Album,
    current: Boolean,
    wallpaper: WallpaperRotationControl?,
    onClose: () -> Unit,
    onChoose: () -> Unit,
) {
    when {
        wallpaper == null -> Unit

        current -> DropdownMenuItem(text = { Text(stringResource(CoreUiR.string.wallpaper_rotation_stop)) }, onClick = {
            onClose()
            wallpaper.stop()
        })

        album.itemCount > 0 -> DropdownMenuItem(
            text = { Text(stringResource(CoreUiR.string.wallpaper_rotation_menu)) },
            onClick = {
                onClose()
                onChoose()
            },
        )
    }
}

/** A collage of the album's best photos with its title (SPEC §8). */
/** The smart filters sheet (AL-6) while [open]. */
@Composable
private fun FiltersSheet(open: Boolean, albumId: Long, onDismiss: () -> Unit) {
    if (open) AlbumFiltersRoute(albumId, onDismiss = onDismiss)
}

/** "Smart filters…" (AL-6), of own albums only. */
@Composable
private fun FiltersItem(own: Boolean, onClose: () -> Unit, onOpen: () -> Unit) {
    if (!own) return
    DropdownMenuItem(text = { Text(stringResource(R.string.album_filters_menu)) }, onClick = {
        onClose()
        onOpen()
    })
}

@Composable
private fun CollageItem(album: Album, onClose: () -> Unit) {
    val collage = LocalCollageLauncher.current?.takeIf { album.itemCount > 0 } ?: return
    DropdownMenuItem(text = { Text(stringResource(R.string.albums_create_collage)) }, onClick = {
        onClose()
        collage.open(CollageSource.Album(album.id))
    })
}

@Composable
private fun GuestItem(album: Album, onClose: () -> Unit, onShow: () -> Unit) {
    if (album.itemCount == 0) return
    DropdownMenuItem(text = { Text(stringResource(CoreUiR.string.guest_menu)) }, onClick = {
        onClose()
        onShow()
    })
}
