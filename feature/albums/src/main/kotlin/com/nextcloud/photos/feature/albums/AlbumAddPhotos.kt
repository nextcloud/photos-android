/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

/**
 * "Add photos" in an open album's top bar (AL-4): from the library (the picker inside the album, own photos that are
 * not in it yet) or from this device (the system photo picker; uploaded, then added).
 */
@Composable
fun AlbumAddPhotosButton(onFromLibrary: () -> Unit, onFromDevice: () -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = stringResource(R.string.albums_add_photos))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.albums_add_from_library)) },
                leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                onClick = {
                    open = false
                    onFromLibrary()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.albums_add_from_device)) },
                leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
                onClick = {
                    open = false
                    onFromDevice()
                },
            )
        }
    }
}
