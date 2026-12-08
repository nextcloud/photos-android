/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.ui.DeviceLockGate
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/**
 * The archive (SPEC §7.13): the archived photos with the library's grid, selection (Unarchive) and viewer, behind the
 * device's lock every time it opens; it locks again when the app goes to the background.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveRoute(
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = {},
    onAddToAlbum: ((fileIds: List<Long>) -> Unit)? = null,
    onShareViaNextcloud: ((fileId: Long) -> Unit)? = null,
) {
    DeviceLockGate(
        reason = stringResource(R.string.archive_unlock_reason),
        lockedTitle = stringResource(R.string.archive_locked),
        locked = { message ->
            Scaffold(
                modifier = modifier,
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(R.string.library_archive_title)) },
                        navigationIcon = {
                            onBack?.let {
                                IconButton(onClick = it) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = stringResource(R.string.library_back),
                                    )
                                }
                            }
                        },
                    )
                },
            ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { message() } }
        },
    ) {
        LibraryRoute(
            images = images,
            onOpenPhoto = onOpenPhoto,
            modifier = modifier,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            archive = true,
        )
    }
}
