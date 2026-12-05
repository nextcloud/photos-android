/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import com.nextcloud.photos.core.model.AlbumCollaborator

/** What the share sheet's controls do; the defaults do nothing, for previews and screenshots. */
data class AlbumShareActions(
    val onQuery: (String) -> Unit = {},
    val onAdd: (AlbumCollaborator) -> Unit = {},
    val onRemove: (AlbumCollaborator) -> Unit = {},
    val onLink: (Boolean) -> Unit = {},
    val onCopyLink: (String) -> Unit = {},
    val onShareLink: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
)
