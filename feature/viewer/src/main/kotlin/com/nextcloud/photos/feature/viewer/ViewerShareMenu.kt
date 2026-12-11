/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind

/**
 * "Share via Nextcloud" (SH-7), "Share as link" (SH-4) and "Open with" (SPEC §7.24) in the viewer's menu, where they
 * are available.
 */
@Composable
internal fun ShareMenuItems(item: MediaItem, files: ViewerFileActions, onDone: () -> Unit) {
    files.onShareViaNextcloud?.let { share ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_share_via_nextcloud)) },
            onClick = {
                onDone()
                share(item)
            },
        )
    }
    // Only the user's own files can be in the link's album (SH-4).
    files.onShareLink?.takeIf { item.isInOwnFiles && item.mountType.isNullOrEmpty() }?.let { shareLink ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_share_link)) },
            onClick = {
                onDone()
                shareLink(item)
            },
        )
    }
    files.onOpenWith?.let { openWith ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_open_with)) },
            onClick = {
                onDone()
                openWith(item)
            },
        )
    }
    // Wallpaper, contact photo (VW-7A): photos only.
    files.onUseAs?.takeIf { item.kind == MediaKind.IMAGE }?.let { useAs ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_use_as)) },
            onClick = {
                onDone()
                useAs(item)
            },
        )
    }
    // Stickers (SPEC §8): photos only.
    files.onSticker?.takeIf { item.kind == MediaKind.IMAGE }?.let { sticker ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_make_sticker)) },
            onClick = {
                onDone()
                sticker(item)
            },
        )
    }
    // Postcards (SPEC §8): photos only.
    files.onPostcard?.takeIf { item.kind == MediaKind.IMAGE }?.let { postcard ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_postcard)) },
            onClick = {
                onDone()
                postcard(item)
            },
        )
    }
}

/** "Share as link" for the viewer's photo (SH-4); not where sharing to other apps is turned off. */
internal fun shareLinkAction(share: ((List<Long>) -> Unit)?, canShare: Boolean): ((MediaItem) -> Unit)? =
    share?.takeIf { canShare }?.let { { item: MediaItem -> it(listOf(item.fileId)) } }
