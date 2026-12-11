/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Place
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/**
 * The photos of a place (MP-2) or of an area of the map (MP-1, a marker or "Photos in this area") with the library's
 * grid: selection, viewer, share and the rest come with it. From the index, so also offline.
 */
@Composable
fun MapPhotosDetail(
    selection: MapSelection,
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)? = null,
    onShareViaNextcloud: ((Long) -> Unit)? = null,
    onShareLink: ((List<Long>) -> Unit)? = null,
) {
    val title = when (selection) {
        is MapSelection.OfPlace -> selection.name
        is MapSelection.OfArea -> stringResource(R.string.places_area_title)
        is MapSelection.OfCountry -> Places.countryName(selection.code)
    }
    LibraryRoute(
        images = images,
        onOpenPhoto = onOpenPhoto,
        onBack = onBack,
        onLogIn = onLogIn,
        onAddToAlbum = onAddToAlbum,
        onShareViaNextcloud = onShareViaNextcloud,
        onShareLink = onShareLink,
        mapSelection = selection,
        folderSlots = FolderSlots(
            title = title,
            empty = {
                StateMessage(
                    icon = Icons.Outlined.Place,
                    title = stringResource(R.string.places_area_empty_title),
                    message = stringResource(R.string.places_area_empty_message),
                )
            },
        ),
    )
}
