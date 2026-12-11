/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextcloud.photos.core.editing.SaveProblem

/**
 * Copy Edits and Paste Edits (as iOS's More menu): the look of this edit for other photos, and the look copied here
 * or in the grid for this one.
 */
@Composable
internal fun LookMenuItems(state: EditorUiState, actions: EditorActions, close: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.editor_copy_edits)) },
        enabled = state.canSavePreset,
        onClick = {
            close()
            actions.onCopyEdits()
        },
    )
    if (state.copiedLook != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.editor_paste_edits)) },
            onClick = {
                close()
                actions.onPasteEdits()
            },
        )
    }
    HorizontalDivider()
}

/**
 * The file entries of the editor's menu (as iOS's More menu): Save as Copy, Overwrite Original… (where the file can be
 * written back), the "Apply Edits to the File" option and Restore Original… (when an original was kept).
 */
@Composable
internal fun FileMenuItems(
    state: EditorUiState,
    actions: EditorActions,
    close: () -> Unit,
    onAsk: (FileQuestion) -> Unit,
) {
    val edited = !state.edits.isIdentity
    DropdownMenuItem(
        text = { Text(stringResource(R.string.editor_save_copy)) },
        enabled = edited,
        onClick = {
            close()
            actions.onSaveCopy()
        },
    )
    if (state.overwriteProblem == null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.editor_overwrite)) },
            enabled = edited,
            onClick = {
                close()
                onAsk(FileQuestion.OVERWRITE)
            },
        )
        val on = state.applyToFile
        val onText = stringResource(if (on) R.string.editor_option_on else R.string.editor_option_off)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.editor_apply_to_file)) },
            trailingIcon = { Checkbox(checked = on, onCheckedChange = null) },
            modifier = Modifier.semantics {
                role = Role.Checkbox
                stateDescription = onText
            },
            onClick = {
                close()
                if (on) actions.onApplyToFile(false) else onAsk(FileQuestion.APPLY_TO_FILE)
            },
        )
    }
    if (state.keptOriginal) {
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.editor_restore)) },
            onClick = {
                close()
                onAsk(FileQuestion.RESTORE)
            },
        )
    }
}

/** The question of [question] (if any), and the problem of the last save (if any). */
@Composable
internal fun FileDialogs(state: EditorUiState, actions: EditorActions, question: FileQuestion?, dismiss: () -> Unit) {
    when (question) {
        FileQuestion.OVERWRITE -> Ask(
            R.string.editor_overwrite_title,
            R.string.editor_overwrite_message,
            R.string.editor_overwrite_confirm,
            dismiss,
        ) { actions.onOverwrite() }

        FileQuestion.APPLY_TO_FILE -> Ask(
            R.string.editor_apply_to_file_title,
            R.string.editor_apply_to_file_message,
            R.string.editor_apply_to_file,
            dismiss,
        ) { actions.onApplyToFile(true) }

        FileQuestion.RESTORE -> Ask(
            R.string.editor_restore_title,
            R.string.editor_restore_message,
            R.string.editor_restore_confirm,
            dismiss,
        ) { actions.onRestoreOriginal() }

        null -> Unit
    }
    state.problem?.let { problem ->
        AlertDialog(
            onDismissRequest = actions.onDismissProblem,
            title = { Text(stringResource(R.string.editor_save_failed)) },
            text = { Text(stringResource(problem.message)) },
            confirmButton = {
                TextButton(onClick = actions.onDismissProblem) { Text(stringResource(R.string.editor_ok)) }
            },
        )
    }
}

@Composable
private fun Ask(title: Int, message: Int, confirm: Int, dismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        confirmButton = {
            TextButton(onClick = {
                dismiss()
                onConfirm()
            }) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/** "Saving…" or "Restoring…" over the editor while it waits (not dismissable). */
@Composable
internal fun WorkingOverlay(work: EditorWork) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(
                    Modifier.padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(
                            when (work) {
                                EditorWork.SAVING -> R.string.editor_saving
                                EditorWork.RESTORING -> R.string.editor_restoring
                            },
                        ),
                    )
                }
            }
        }
    }
}

private val SaveProblem.message: Int
    get() = when (this) {
        SaveProblem.READ_ONLY -> R.string.editor_problem_read_only
        SaveProblem.UNSUPPORTED_FORMAT -> R.string.editor_problem_format
        SaveProblem.CHANGED_ON_SERVER -> R.string.editor_problem_changed
        SaveProblem.VERSIONS_UNAVAILABLE -> R.string.editor_problem_versions
        SaveProblem.FAILED -> R.string.editor_problem_failed
    }
