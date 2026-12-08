/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.data.outbox.PendingArchive

/** "Archived" or "Moved back to the library" with Undo (SPEC §7.13). */
@Composable
internal fun ArchivedSnackbar(snackbar: SnackbarHostState, archived: PendingArchive?, viewModel: ViewerViewModel) {
    val text = archived?.let {
        stringResource(if (it.archived) R.string.viewer_archived else R.string.viewer_unarchived)
    }
    val undoText = stringResource(R.string.viewer_undo)
    LaunchedEffect(archived) {
        if (text == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(text, actionLabel = undoText)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoArchive() else viewModel.dismissArchived()
    }
}
