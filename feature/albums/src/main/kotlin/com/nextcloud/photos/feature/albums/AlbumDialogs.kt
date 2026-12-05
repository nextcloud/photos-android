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
import com.nextcloud.photos.core.model.Album

/**
 * Name (and for a new album, location) of an album (AL-3). The name is checked as it is typed: not empty, no slashes,
 * not the name of another album.
 */
@Composable
fun AlbumNameDialog(
    title: String,
    confirmLabel: String,
    nameError: (String) -> AlbumNameError?,
    onConfirm: (name: String, location: String) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = "",
    withLocation: Boolean = false,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var location by rememberSaveable { mutableStateOf("") }
    val error = nameError(name)
    val unchanged = name.trim() == initialName && initialName.isNotEmpty()
    val canConfirm = error == null && !unchanged
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val confirm = { if (canConfirm) onConfirm(name, location) }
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
                        imeAction = if (withLocation) ImeAction.Next else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.focusRequester(focus),
                )
                if (withLocation) {
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text(stringResource(R.string.albums_location)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirm() }),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = confirm, enabled = canConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    )
}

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

/** Which album dialog is open. */
sealed interface AlbumDialog {
    data object Create : AlbumDialog

    data class Rename(val album: Album) : AlbumDialog

    data class Delete(val album: Album) : AlbumDialog
}

/**
 * The album dialogs on the current account's albums: create (then [onCreated] with the new album's id), rename,
 * delete (then [onDeleted]).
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
    viewModel.state.collectAsStateWithLifecycle()
    when (dialog) {
        null -> Unit

        AlbumDialog.Create -> AlbumNameDialog(
            title = stringResource(R.string.albums_new),
            confirmLabel = stringResource(R.string.albums_create),
            nameError = { viewModel.nameError(it) },
            onConfirm = { name, location ->
                onDismiss()
                viewModel.create(name, location, onCreated)
            },
            onDismiss = onDismiss,
            withLocation = true,
        )

        is AlbumDialog.Rename -> AlbumNameDialog(
            title = stringResource(R.string.albums_rename_title),
            confirmLabel = stringResource(R.string.albums_save),
            nameError = { viewModel.nameError(it, dialog.album.id) },
            onConfirm = { name, _ ->
                onDismiss()
                viewModel.rename(dialog.album.id, name)
            },
            onDismiss = onDismiss,
            initialName = dialog.album.name,
        )

        is AlbumDialog.Delete -> DeleteAlbumDialog(dialog.album.name, onConfirm = {
            viewModel.delete(dialog.album.id)
            onDeleted(dialog.album.id)
        }, onDismiss = onDismiss)
    }
}
