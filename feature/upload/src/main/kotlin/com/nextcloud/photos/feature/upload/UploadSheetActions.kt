/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import com.nextcloud.photos.core.domain.albums.AlbumNameError
import com.nextcloud.photos.core.model.AccountId

/** Callbacks of the upload sheet. */
data class UploadSheetActions(
    val onAccount: (AccountId) -> Unit = {},
    val onChangeFolder: () -> Unit = {},
    val onBrowse: (String) -> Unit = {},
    val onBrowseUp: () -> Unit = {},
    val onUseFolder: () -> Unit = {},
    val onCloseBrowser: () -> Unit = {},
    /** "Change" on the album row (AL-4). */
    val onChangeAlbum: () -> Unit = {},
    /** An album of the list, or none with null. */
    val onAlbum: (Long?) -> Unit = {},
    /** A new album with this name. */
    val onNewAlbum: (String) -> Unit = {},
    val onCloseAlbums: () -> Unit = {},
    val albumNameError: (String) -> AlbumNameError? = { null },
    val onUpload: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)
