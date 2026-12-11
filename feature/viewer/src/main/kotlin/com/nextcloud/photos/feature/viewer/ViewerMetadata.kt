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
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.ui.MetadataEditLauncher

/** "Adjust date and time…" and "Set location…" in the viewer's menu (SPEC §7.16). */
@Composable
internal fun MetadataMenuItems(onEdit: (MetadataEditMode) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.viewer_adjust_date)) },
        onClick = { onEdit(MetadataEditMode.DATE) },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.viewer_set_location)) },
        onClick = { onEdit(MetadataEditMode.PLACE) },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.viewer_rename)) },
        onClick = { onEdit(MetadataEditMode.RENAME) },
    )
}

/** The info pane's edit buttons for date and place, on the user's own files (SPEC §7.4, §7.16). */
internal fun infoEdits(item: MediaItem?, viewModel: ViewerViewModel, launcher: MetadataEditLauncher?): InfoEdits? {
    val own = item?.takeIf { it.isInOwnFiles && it.mountType.isNullOrEmpty() } ?: return null
    if (launcher == null) return null
    return InfoEdits { mode -> launcher.open(viewModel.filesOf(viewModel.leaderOf(own.fileId)), mode) }
}
