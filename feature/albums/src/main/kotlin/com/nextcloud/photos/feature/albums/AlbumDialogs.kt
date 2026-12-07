/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.albums.AlbumNameError
import com.nextcloud.photos.core.model.Album

/** What the album dialog shows and starts with (AL-3). */
data class AlbumFieldsInput(
    val name: String = "",
    val location: String = "",
    val description: String = "",
    /** The location field (new albums, editing). */
    val withLocation: Boolean = false,
    /** The description field, on servers that keep album descriptions (Photos with the extended API, AL-7). */
    val withDescription: Boolean = false,
)

/**
 * Name, location and description of an album (AL-3). The name is checked as it is typed: not empty, no slashes, not
 * the name of another album. When editing ([initial] has a name), nothing changed means nothing to save.
 */
@Composable
fun AlbumNameDialog(
    title: String,
    confirmLabel: String,
    nameError: (String) -> AlbumNameError?,
    onConfirm: (AlbumFieldsInput) -> Unit,
    onDismiss: () -> Unit,
    initial: AlbumFieldsInput = AlbumFieldsInput(),
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var location by rememberSaveable { mutableStateOf(initial.location) }
    var description by rememberSaveable { mutableStateOf(initial.description) }
    val error = nameError(name)
    val input = initial.copy(name = name.trim(), location = location.trim(), description = description.trim())
    val unchanged = initial.name.isNotEmpty() && input == initial
    val canConfirm = error == null && !unchanged
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val confirm = { if (canConfirm) onConfirm(input) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.albums_name)) },
                    singleLine = true,
                    isError = error == AlbumNameError.EXISTS || error == AlbumNameError.INVALID,
                    supportingText = error?.message()?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = if (initial.withLocation) ImeAction.Next else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.focusRequester(focus),
                )
                if (initial.withLocation) {
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text(stringResource(R.string.albums_location)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = if (initial.withDescription) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirm() }),
                    )
                }
                if (initial.withDescription) {
                    OutlinedTextField(
                        value = description,
                        // The server keeps at most 2000 characters (photos-extended-api.md).
                        onValueChange = { description = it.take(MAX_DESCRIPTION) },
                        label = { Text(stringResource(R.string.albums_description)) },
                        minLines = DESCRIPTION_LINES,
                        maxLines = DESCRIPTION_MAX_LINES,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = confirm, enabled = canConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    )
}

/** `nc:description` holds at most this many characters (AL-7). */
const val MAX_DESCRIPTION = 2000
private const val DESCRIPTION_LINES = 2
private const val DESCRIPTION_MAX_LINES = 6

@Composable
private fun AlbumNameError.message(): String? = when (this) {
    AlbumNameError.EMPTY -> null
    AlbumNameError.INVALID -> stringResource(R.string.albums_name_invalid)
    AlbumNameError.EXISTS -> stringResource(R.string.albums_name_exists)
}

/** "Delete "Lisbon"?" — the photos stay (AL-3). */
@Composable
fun DeleteAlbumDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.albums_delete_title, name)) },
        text = { Text(stringResource(R.string.albums_delete_message)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(R.string.albums_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    )
}

/**
 * "Leave "Lisbon"?" (SH-3): the album goes from the user's list, and the server takes out the photos they added; the
 * photos themselves stay in their files.
 */
@Composable
fun LeaveAlbumDialog(name: String, owner: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.albums_leave_title, name)) },
        text = { Text(stringResource(R.string.albums_leave_message, owner)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(stringResource(R.string.albums_leave)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    )
}

/** Which album dialog is open. */
sealed interface AlbumDialog {
    data object Create : AlbumDialog

    /** Name, location and description (AL-3). */
    data class Edit(val album: Album) : AlbumDialog

    data class Delete(val album: Album) : AlbumDialog

    /** Leave an album shared with the user (SH-3). */
    data class Leave(val album: Album) : AlbumDialog
}

/**
 * The album dialogs on the current account's albums: create (then [onCreated] with the new album's id), edit, delete
 * or leave (then [onDeleted]).
 */
@Composable
fun AlbumDialogHost(
    dialog: AlbumDialog?,
    onDismiss: () -> Unit,
    onCreated: (Long) -> Unit = {},
    onDeleted: (Long) -> Unit = {},
    viewModel: AlbumsViewModel = hiltViewModel(),
) {
    // Validation needs the album list.
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (dialog) {
        null -> Unit

        AlbumDialog.Create -> AlbumNameDialog(
            title = stringResource(R.string.albums_new),
            confirmLabel = stringResource(R.string.albums_create),
            nameError = { viewModel.nameError(it) },
            onConfirm = { input ->
                onDismiss()
                viewModel.create(input.name, input.location, input.description, onCreated)
            },
            onDismiss = onDismiss,
            initial = AlbumFieldsInput(withLocation = true, withDescription = state.descriptions),
        )

        is AlbumDialog.Edit -> AlbumNameDialog(
            title = stringResource(R.string.albums_edit_title),
            confirmLabel = stringResource(R.string.albums_save),
            nameError = { viewModel.nameError(it, dialog.album.id) },
            onConfirm = { input ->
                onDismiss()
                viewModel.edit(dialog.album.id, input)
            },
            onDismiss = onDismiss,
            initial = AlbumFieldsInput(
                name = dialog.album.name,
                location = dialog.album.location,
                description = dialog.album.description,
                withLocation = true,
                withDescription = state.descriptions,
            ),
        )

        is AlbumDialog.Delete -> DeleteAlbumDialog(dialog.album.name, onConfirm = {
            viewModel.delete(dialog.album.id)
            onDeleted(dialog.album.id)
        }, onDismiss = onDismiss)

        // Leaving is a delete in the shared album's place on the server (SH-3).
        is AlbumDialog.Leave -> LeaveAlbumDialog(
            name = dialog.album.name,
            owner = dialog.album.owner?.displayName.orEmpty(),
            onConfirm = {
                viewModel.delete(dialog.album.id)
                onDeleted(dialog.album.id)
            },
            onDismiss = onDismiss,
        )
    }
}
