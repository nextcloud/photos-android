/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/** The photos of a bar of Insights (SPEC §7.8: "35 mm", "Nikon D700", "Keepers: …") in the library's grid. */
@Suppress("LongParameterList") // the grid's actions, as the other collections get them
@Composable
fun InsightsPhotosDetail(
    filter: String,
    title: String,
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
        insights = filter,
        folderSlots = FolderSlots(
            title = title,
            empty = {
                StateMessage(
                    icon = Icons.Outlined.CameraAlt,
                    title = stringResource(R.string.insights_photos_empty_title),
                    message = stringResource(R.string.insights_photos_empty_message),
                )
            },
        ),
    )
}
