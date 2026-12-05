/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The open album's top bar actions: "Share album" (SH-1, SH-2) when the server shares albums, and the menu (AL-3):
 * rename, delete, available offline (AL-8); after a delete the album closes ([onDeleted]).
 */
@Composable
fun AlbumMenu(albumId: Long, onDeleted: () -> Unit, viewModel: AlbumsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val album = state.albums.find { it.id == albumId } ?: return
    var open by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<AlbumDialog?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    if (state.sharingAvailable) {
        IconButton(onClick = { sharing = true }) {
            Icon(Icons.Outlined.PersonAdd, contentDescription = stringResource(R.string.albums_share))
        }
    }
    if (sharing) AlbumShareSheet(albumId, onDismiss = { sharing = false })
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.albums_menu))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.albums_rename)) }, onClick = {
                open = false
                dialog = AlbumDialog.Rename(album)
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.albums_delete)) }, onClick = {
                open = false
                dialog = AlbumDialog.Delete(album)
            })
            // AL-8: its photos stay on the device and follow the album (SPEC §7.19).
            val offlineLabel =
                if (album.availableOffline) R.string.albums_remove_offline else R.string.albums_make_offline
            DropdownMenuItem(text = { Text(stringResource(offlineLabel)) }, onClick = {
                open = false
                viewModel.setOffline(album.id, keep = !album.availableOffline)
            })
        }
    }
    AlbumDialogHost(dialog, onDismiss = { dialog = null }, onDeleted = { onDeleted() }, viewModel = viewModel)
}
