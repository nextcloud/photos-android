/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.MetadataEditResult
import com.nextcloud.photos.core.model.MetadataProblem

/**
 * "Adjust date and time…" and "Set location…" for [fileIds] (SPEC §7.16, as iOS `BatchFixSheet`) as a bottom sheet
 * over the screen it was opened from, on [mode].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataEditSheet(
    fileIds: List<Long>,
    mode: MetadataEditMode,
    onDismiss: () -> Unit,
    viewModel: MetadataEditViewModel = hiltViewModel(),
    map: LocationPickerMap = MapLibreLocationPicker,
    trackMap: TrackMap = MapLibreTrackMap,
) {
    LaunchedEffect(fileIds, mode) { viewModel.open(fileIds, mode) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The map takes drags; the sheet only closes with Cancel, Done or a tap outside.
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, sheetGesturesEnabled = false) {
        MetadataEditContent(
            state = state,
            actions = MetadataEditActions(
                onMode = viewModel::setMode,
                onDate = viewModel::setDate,
                onPlace = viewModel::setPlace,
                onPlaceQuery = viewModel::setPlaceQuery,
                onPlaceSearch = viewModel::searchPlace,
                onPlaceChosen = viewModel::choosePlace,
                onRename = viewModel::setRename,
                onTrack = viewModel::setTrack,
                onTrackFiles = viewModel::loadTrack,
                onApply = viewModel::apply,
                onUndo = { viewModel.undo(onDismiss) },
                onClose = onDismiss,
            ),
            map = map,
            trackMap = trackMap,
        )
    }
}

/** What the sheet does. */
@Suppress("LongParameterList") // one callback per thing the user can do in the sheet
class MetadataEditActions(
    val onMode: (MetadataEditMode) -> Unit = {},
    val onDate: (DateForm) -> Unit = {},
    val onPlace: (PlaceForm) -> Unit = {},
    val onPlaceQuery: (String) -> Unit = {},
    val onPlaceSearch: () -> Unit = {},
    val onPlaceChosen: (PlaceResult) -> Unit = {},
    val onRename: (RenameForm) -> Unit = {},
    val onTrack: (TrackForm) -> Unit = {},
    val onTrackFiles: (List<TrackFile>) -> Unit = {},
    val onApply: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** The sheet's content: the tabs with their forms and previews, the progress while applying, then the result. */
@Composable
fun MetadataEditContent(
    state: MetadataEditUiState,
    actions: MetadataEditActions,
    modifier: Modifier = Modifier,
    map: LocationPickerMap = MapLibreLocationPicker,
    trackMap: TrackMap = MapLibreTrackMap,
) {
    Column(modifier.fillMaxWidth()) {
        Header(state, actions)
        val progress = state.progress
        val result = state.result
        when {
            !state.loaded -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))

            progress != null -> Column(Modifier.fillMaxWidth().padding(24.dp)) {
                LinearProgressIndicator(
                    progress = { progress.done.toFloat() / progress.total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.organize_progress, progress.done, progress.total),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            result != null -> ResultList(result, state.undoing, actions.onUndo)

            else -> {
                PrimaryTabRow(selectedTabIndex = state.mode.ordinal) {
                    Tab(
                        selected = state.mode == MetadataEditMode.DATE,
                        onClick = { actions.onMode(MetadataEditMode.DATE) },
                        text = { Text(stringResource(R.string.organize_tab_date)) },
                    )
                    Tab(
                        selected = state.mode == MetadataEditMode.PLACE,
                        onClick = { actions.onMode(MetadataEditMode.PLACE) },
                        text = { Text(stringResource(R.string.organize_tab_place)) },
                    )
                    Tab(
                        selected = state.mode == MetadataEditMode.RENAME,
                        onClick = { actions.onMode(MetadataEditMode.RENAME) },
                        text = { Text(stringResource(R.string.organize_tab_name)) },
                    )
                    Tab(
                        selected = state.mode == MetadataEditMode.TRACK,
                        onClick = { actions.onMode(MetadataEditMode.TRACK) },
                        text = { Text(stringResource(R.string.organize_tab_track)) },
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().testTag(FORM_TAG)) {
                    when (state.mode) {
                        MetadataEditMode.DATE -> dateForm(state, actions.onDate)
                        MetadataEditMode.PLACE -> placeForm(state, actions, map)
                        MetadataEditMode.RENAME -> renameForm(state, actions.onRename)
                        MetadataEditMode.TRACK -> trackForm(state, actions, trackMap)
                    }
                    item(key = "notes") { Notes(state) }
                }
            }
        }
    }
}

@Composable
private fun Header(state: MetadataEditUiState, actions: MetadataEditActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(R.plurals.organize_title, state.photos.size, state.photos.size),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        if (state.result != null) {
            TextButton(onClick = actions.onClose) { Text(stringResource(R.string.organize_done)) }
        } else {
            TextButton(onClick = actions.onClose, enabled = state.progress == null) {
                Text(stringResource(R.string.organize_cancel))
            }
            TextButton(
                onClick = actions.onApply,
                enabled = state.loaded && state.progress == null && state.hasChanges,
            ) { Text(stringResource(R.string.organize_apply)) }
        }
    }
}

/** Where the change is written on this server, and what it skips. */
@Composable
private fun Notes(state: MetadataEditUiState) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.writesIntoFiles &&
            state.mode != MetadataEditMode.RENAME
        ) {
            Note(Icons.Outlined.Info, stringResource(R.string.organize_into_files))
        }
        if (state.skipped > 0) {
            Note(
                Icons.Outlined.WarningAmber,
                pluralStringResource(R.plurals.organize_skipped, state.skipped, state.skipped),
                warning = true,
            )
        }
    }
}

@Composable
private fun Note(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, warning: Boolean = false) {
    val color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(NOTE_ICON))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/** What Apply did: how many changed, which were not and why, and Undo. */
@Composable
private fun ResultList(result: MetadataEditResult, undoing: Boolean, onUndo: () -> Unit) {
    LazyColumn(Modifier.fillMaxWidth().testTag(RESULT_TAG)) {
        item(key = "summary") {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val changed = result.changed > 0
                Icon(
                    if (changed) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = if (changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(RESULT_ICON),
                )
                Text(
                    pluralStringResource(R.plurals.organize_changed, result.changed, result.changed),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (result.rewroteFiles && changed) {
                    Text(
                        stringResource(R.string.organize_rewrote),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (changed && result.canUndo) {
                    FilledTonalButton(onClick = onUndo, enabled = !undoing) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                        Text(stringResource(R.string.organize_undo), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        if (result.problems.isNotEmpty()) {
            item(key = "problems") {
                Text(
                    stringResource(R.string.organize_not_changed),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(result.problems) { (name, problem) ->
                ListItem(
                    headlineContent = { Text(name) },
                    supportingContent = { Text(stringResource(problem.label())) },
                )
            }
        }
    }
}

internal fun MetadataProblem.label(): Int = when (this) {
    MetadataProblem.READ_ONLY -> R.string.organize_problem_read_only
    MetadataProblem.UNSUPPORTED_FORMAT -> R.string.organize_problem_format
    MetadataProblem.CHANGED_ON_SERVER -> R.string.organize_problem_changed
    MetadataProblem.FAILED -> R.string.organize_problem_failed
    MetadataProblem.NAME_TAKEN -> R.string.organize_problem_name_taken
}

/** Adds a section heading to a form. */
internal fun LazyListScope.heading(key: String, text: Int) {
    item(key = key) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

/** Adds a section's explanation. */
internal fun LazyListScope.footer(key: String, text: Int) {
    item(key = key) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/** The sheet's form, for tests. */
const val FORM_TAG = "metadata-form"

/** The result list, for tests. */
const val RESULT_TAG = "metadata-result"

private val NOTE_ICON = 18.dp
private val RESULT_ICON = 48.dp
