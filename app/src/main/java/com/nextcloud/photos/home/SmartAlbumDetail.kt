/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SavedSearch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.search.smartAlbumName

/** A smart album's photos (SR-5) in the library's grid, with its name as the title. */
@Composable
fun SmartAlbumDetail(
    id: String,
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)? = null,
    onShareViaNextcloud: ((Long) -> Unit)? = null,
    onShareLink: ((List<Long>) -> Unit)? = null,
) {
    LibraryRoute(
        images = images,
        onOpenPhoto = onOpenPhoto,
        onBack = onBack,
        onLogIn = onLogIn,
        onAddToAlbum = onAddToAlbum,
        onShareViaNextcloud = onShareViaNextcloud,
        onShareLink = onShareLink,
        smartAlbum = id,
        folderSlots = FolderSlots(
            title = smartAlbumName(id).orEmpty(),
            empty = {
                StateMessage(
                    icon = Icons.Outlined.SavedSearch,
                    title = stringResource(R.string.smart_album_empty_title),
                    message = stringResource(R.string.smart_album_empty_message),
                )
            },
        ),
    )
}
