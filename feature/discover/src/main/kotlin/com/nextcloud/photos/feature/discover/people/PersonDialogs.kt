/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.ui.LocalStickerPackLauncher
import com.nextcloud.photos.core.ui.LocalThroughTheYearsLauncher
import com.nextcloud.photos.feature.discover.R

/** Names or renames a person (PE-3); [error] says why the last name was refused. */
@Composable
fun PersonNameDialog(
    person: Person,
    error: PersonActionError?,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    working: Boolean = false,
) {
    Dialog(onDismissRequest = onDismiss) {
        PersonNameCard(person, error, onSave, onDismiss, working, autoFocus = true)
    }
}

/**
 * The content of [PersonNameDialog]. The field takes the focus ([autoFocus]; off for screenshots, as its cursor
 * blinks).
 */
@Composable
fun PersonNameCard(
    person: Person,
    error: PersonActionError?,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    working: Boolean = false,
    autoFocus: Boolean = false,
) {
    var name by rememberSaveable(person.id) { mutableStateOf(if (person.unnamed) "" else person.name) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(if (person.unnamed) R.string.people_add_name else R.string.people_rename_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.people_name)) },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(personErrorText(it)) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (!working) onSave(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.people_cancel)) }
                TextButton(onClick = { onSave(name) }, enabled = !working && name.isNotBlank()) {
                    Text(stringResource(R.string.people_save))
                }
            }
        }
    }
}

/** "Remove this person?" (PE-3, as iOS): the photos stay. */
@Composable
fun RemovePersonDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.people_remove_title)) },
        text = { Text(stringResource(R.string.people_remove_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.people_remove), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.people_cancel)) } },
    )
}

/**
 * Picks another person (PE-3): to merge with ("Merge with…") or to move photos to ("Move to another person…"), where
 * [allowNew] also offers a new person by name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonPickerSheet(
    title: String,
    people: List<Person>,
    covers: PersonCovers,
    onPick: (Person) -> Unit,
    onDismiss: () -> Unit,
    allowNew: Boolean = false,
    onNew: (String) -> Unit = {},
    error: PersonActionError? = null,
    working: Boolean = false,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        PersonPicker(title, people, covers, onPick, allowNew, onNew, error, working)
    }
}

/** The content of [PersonPickerSheet]: the title, a new person's name where allowed, and the people. */
@Composable
fun PersonPicker(
    title: String,
    people: List<Person>,
    covers: PersonCovers,
    onPick: (Person) -> Unit,
    allowNew: Boolean = false,
    onNew: (String) -> Unit = {},
    error: PersonActionError? = null,
    working: Boolean = false,
) {
    var newName by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(bottom = 24.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        if (allowNew) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.people_new_person)) },
                    singleLine = true,
                    isError = error?.isNameProblem == true,
                    supportingText = error?.takeIf { it.isNameProblem }?.let { { Text(personErrorText(it)) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onNew(newName) }, enabled = !working && newName.isNotBlank()) {
                    Text(stringResource(R.string.people_create))
                }
            }
        }
        LazyColumn {
            items(people, key = { it.id }) { person ->
                PersonRow(person, covers, enabled = !working) { onPick(person) }
            }
        }
    }
}

@Composable
private fun PersonRow(person: Person, covers: PersonCovers, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FaceCover(person.cover, covers, Modifier.size(AVATAR))
        Column(Modifier.weight(1f)) {
            Text(
                personName(person),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                pluralStringResource(R.plurals.people_photos, person.count, person.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The menu of a person's grid (PE-3, as iOS): Rename…, Merge with…, Hide or Show person, Remove person…; for the top
 * bar of the grid.
 */
@Composable
fun PersonMenu(state: PersonUiState, viewModel: PersonViewModel) {
    val person = state.person ?: return
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, stringResource(R.string.people_person_menu))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        val items = listOf(
            (if (person.unnamed) R.string.people_add_name else R.string.people_rename) to {
                viewModel.open(PersonDialog.Rename)
            },
            R.string.people_merge to { viewModel.open(PersonDialog.Merge) },
            (if (person.hidden) R.string.people_show_person else R.string.people_hide_person) to {
                viewModel.setHidden(!person.hidden)
            },
            R.string.people_remove_menu to { viewModel.open(PersonDialog.Remove) },
        ).toMutableList()
        // "Make sticker pack" (SPEC §8, as iOS): for a named person, before Remove.
        val stickers = LocalStickerPackLauncher.current
        if (stickers != null && !person.unnamed) {
            items.add(items.lastIndex, R.string.people_sticker_pack to { stickers.open(person.name) })
        }
        // "Through the years" (SPEC §8, as iOS §16.6): a named person's face across the years, before Remove.
        val years = LocalThroughTheYearsLauncher.current
        if (years != null && !person.unnamed) {
            items.add(items.lastIndex, R.string.people_through_the_years to { years.open(person.name) })
        }
        items.forEach { (label, action) ->
            DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                open = false
                action()
            })
        }
    }
}

/** The dialogs and sheets of a person's grid (PE-3). */
@Composable
fun PersonDialogs(state: PersonUiState, viewModel: PersonViewModel, covers: PersonCovers) {
    val close = {
        viewModel.open(null)
        viewModel.messageShown()
    }
    val dialog = state.dialog
    if (dialog is PersonDialog.Move) {
        PersonPickerSheet(
            title = if (state.unassigned) {
                stringResource(R.string.people_assign_title)
            } else {
                pluralStringResource(R.plurals.people_move_title, dialog.fileIds.size, dialog.fileIds.size)
            },
            people = state.others,
            covers = covers,
            onPick = { viewModel.move(it) },
            onDismiss = close,
            allowNew = true,
            onNew = { viewModel.move(null, it) },
            error = state.error,
            working = state.working,
        )
        return
    }
    val person = state.person ?: return
    when (dialog) {
        null, is PersonDialog.Move -> Unit

        PersonDialog.Rename -> PersonNameDialog(
            person = person,
            error = state.error?.takeIf { it.isNameProblem },
            onSave = viewModel::rename,
            onDismiss = close,
            working = state.working,
        )

        PersonDialog.Merge -> PersonPickerSheet(
            title = stringResource(R.string.people_merge_title, personName(person)),
            people = state.others,
            covers = covers,
            onPick = viewModel::merge,
            onDismiss = close,
            working = state.working,
        )

        PersonDialog.Remove -> RemovePersonDialog(onConfirm = viewModel::remove, onDismiss = close)
    }
}

private val AVATAR = 48.dp
