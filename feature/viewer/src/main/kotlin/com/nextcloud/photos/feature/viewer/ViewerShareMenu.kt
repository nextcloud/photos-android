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

/** "Share via Nextcloud" (SH-7) and "Open with" (SPEC §7.24) in the viewer's menu, where they are available. */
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
    files.onOpenWith?.let { openWith ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.viewer_open_with)) },
            onClick = {
                onDone()
                openWith(item)
            },
        )
    }
}
