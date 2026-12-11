/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * "Moved to Recently deleted", "Removed from the album", "Archived" and "Pasted edits" with Undo (SPEC §7.3, AL-5,
 * §7.13, §7.16).
 */
@Composable
internal fun UndoSnackbars(state: LibraryUiState, selection: SelectionActions, snackbar: SnackbarHostState) {
    val deletedText = state.deleted?.let {
        val text = if (it.fromAlbum) R.plurals.library_removed_from_album else R.plurals.library_deleted
        pluralStringResource(text, it.count, it.count)
    }
    val undoText = stringResource(R.string.library_undo)
    LaunchedEffect(state.deleted) {
        val text = deletedText ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(text, actionLabel = undoText, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) selection.onUndoDelete() else selection.onDeletedDismissed()
    }
    val archivedText = state.archived?.let {
        val text = if (it.unarchived) R.plurals.library_unarchived else R.plurals.library_archived
        pluralStringResource(text, it.count, it.count)
    }
    LaunchedEffect(state.archived) {
        val text = archivedText ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(text, actionLabel = undoText, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) selection.onUndoArchive() else selection.onArchivedDismissed()
    }
    val pastedText = state.pasted?.let { pluralStringResource(R.plurals.library_pasted_edits, it.count, it.count) }
    LaunchedEffect(state.pasted) {
        val text = pastedText ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(text, actionLabel = undoText, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) selection.onUndoPaste() else selection.onPastedDismissed()
    }
    LookSnackbar(state, selection, snackbar, undoText)
}

/** "Edited 12 photos" after a look was written into files, Undo for the photos that got it as a recipe. */
@Composable
private fun LookSnackbar(
    state: LibraryUiState,
    selection: SelectionActions,
    snackbar: SnackbarHostState,
    undoText: String,
) {
    val lookText = state.lookResult?.let {
        val edited = pluralStringResource(R.plurals.library_edited_photos, it.edited, it.edited)
        val failed = it.failed.takeIf { count -> count > 0 }
            ?.let { count -> pluralStringResource(R.plurals.library_not_edited, count, count) }
        listOfNotNull(edited, failed).joinToString(" ")
    }
    LaunchedEffect(state.lookResult) {
        val text = lookText ?: return@LaunchedEffect
        // Only the photos that got the look as a recipe can be undone; written files keep their kept original.
        val undo = undoText.takeIf { state.lookResult?.pasted?.count?.let { it > 0 } == true }
        val result = snackbar.showSnackbar(text, actionLabel = undo, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) selection.onUndoLook() else selection.onLookResultDismissed()
    }
}
