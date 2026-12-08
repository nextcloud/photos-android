/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TagMark
import com.nextcloud.photos.feature.discover.R

/** "Tags…" for [fileIds] (SPEC §7.10, TG-2) as a bottom sheet over the screen it was opened from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagPickerSheet(fileIds: List<Long>, onDismiss: () -> Unit, viewModel: TagPickerViewModel = hiltViewModel()) {
    LaunchedEffect(fileIds) { viewModel.setFiles(fileIds) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        TagPicker(
            state = state,
            actions = TagPickerActions(
                onQuery = viewModel::setQuery,
                onToggle = viewModel::toggle,
                onCreate = viewModel::create,
                onDone = onDismiss,
            ),
        )
    }
}

/** What the tag picker does. */
class TagPickerActions(
    val onQuery: (String) -> Unit = {},
    val onToggle: (Tag) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onDone: () -> Unit = {},
)

/**
 * The tag picker's content (TG-2): a field that finds a tag or names a new one, the tags with a box that is checked
 * when all photos have the tag, half when some have it; notes on what is offline or can't change. Tags are shared with
 * Files and the web.
 */
@Composable
fun TagPicker(state: TagPickerUiState, actions: TagPickerActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.tags_picker_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = actions.onDone) { Text(stringResource(R.string.tags_picker_done)) }
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            label = { Text(stringResource(R.string.tags_picker_find)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            enabled = state.loaded,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { actions.onCreate() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Notes(state)
        if (!state.loaded) {
            PickerSkeleton()
            return@Column
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            if (state.canCreate) {
                item(key = "create") {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.tags_picker_create, state.query.trim()))
                        },
                        leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                        modifier = Modifier.triStateToggleable(
                            state = ToggleableState.Off,
                            enabled = !state.creating,
                            role = Role.Button,
                            onClick = actions.onCreate,
                        ),
                    )
                }
            }
            items(state.shown, key = { it.id }) { tag -> TagRow(tag, state, actions) }
            if (state.shown.isEmpty() && !state.canCreate) {
                item(key = "none") {
                    Text(
                        stringResource(
                            if (state.tags.isEmpty()) R.string.tags_picker_none else R.string.tags_picker_no_match,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    )
                }
            }
            item(key = "footer") {
                Text(
                    stringResource(R.string.tags_picker_shared),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/** Offline, a failed create, and photos whose tags can't change. */
@Composable
private fun Notes(state: TagPickerUiState) {
    val notes = buildList {
        if (state.offline) add(stringResource(R.string.tags_picker_offline))
        if (state.createFailed) add(stringResource(R.string.tags_picker_create_failed))
        when {
            !state.loaded -> Unit

            state.editable == 0 -> add(stringResource(R.string.tags_picker_read_only))

            state.readOnly > 0 -> add(
                pluralStringResource(R.plurals.tags_picker_some_read_only, state.readOnly, state.readOnly),
            )
        }
    }
    notes.forEach { note ->
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun TagRow(tag: Tag, state: TagPickerUiState, actions: TagPickerActions) {
    val toggle = when (state.mark(tag)) {
        TagMark.ALL -> ToggleableState.On
        TagMark.SOME -> ToggleableState.Indeterminate
        TagMark.NONE -> ToggleableState.Off
    }
    val enabled = state.canChange(tag)
    ListItem(
        headlineContent = { Text(tag.name) },
        leadingContent = {
            Icon(
                Icons.AutoMirrored.Outlined.Label,
                contentDescription = null,
                tint = tagColor(tag.color) ?: MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = { TriStateCheckbox(state = toggle, onClick = null, enabled = enabled) },
        colors = ListItemDefaults.colors(),
        modifier = Modifier.triStateToggleable(
            state = toggle,
            enabled = enabled,
            role = Role.Checkbox,
            onClick = { actions.onToggle(tag) },
        ),
    )
}

/** Grey rows while the tags load (SPEC §6.3). */
@Composable
private fun PickerSkeleton() {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        repeat(SKELETON_ROWS) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(color))
                Box(
                    Modifier.padding(
                        start = 16.dp,
                    ).fillMaxWidth(ROW_WIDTH).height(14.dp).clip(CircleShape).background(color),
                )
            }
        }
    }
}

private const val SKELETON_ROWS = 5
private const val ROW_WIDTH = 0.6f
