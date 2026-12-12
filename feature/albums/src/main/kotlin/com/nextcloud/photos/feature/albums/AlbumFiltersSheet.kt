/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AlbumFilters
import com.nextcloud.photos.core.network.NetworkException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject

/** The smart filters sheet of an album (AL-6): the filters being edited, saving, a failure, done. */
data class AlbumFiltersUiState(
    val albumId: Long = 0,
    val filters: AlbumFilters = AlbumFilters(),
    /** How many of the album's photos the saved filters pulled in. */
    val filtered: Int = 0,
    /** The server knows name filters (Nextcloud 35+). */
    val names: Boolean = false,
    val saving: Boolean = false,
    val failed: Boolean = false,
    val done: Boolean = false,
)

/** Edits an own album's smart filters (AL-6) and saves them on the server. */
@HiltViewModel
class AlbumFiltersViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val albums: AlbumRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AlbumFiltersUiState())
    val state: StateFlow<AlbumFiltersUiState> = mutableState.asStateFlow()

    /** Starts editing [albumId]'s filters, as last read from the server. */
    fun open(albumId: Long) {
        if (mutableState.value.albumId == albumId && !mutableState.value.done) return
        mutableState.value = AlbumFiltersUiState(albumId = albumId)
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val album = albums.album(account.id, albumId).first() ?: return@launch
            val major = features.observeCurrent(account)?.version?.major ?: 0
            mutableState.update {
                it.copy(filters = album.filters, names = major >= NAME_FILTER_MAJOR || album.filters.names.isNotEmpty())
            }
            albums.filteredCount(account.id, albumId).collect { count ->
                mutableState.update { it.copy(filtered = count) }
            }
        }
    }

    fun change(filters: AlbumFilters) = mutableState.update { it.copy(filters = filters, failed = false) }

    fun save() {
        val current = mutableState.value
        if (current.saving) return
        mutableState.update { it.copy(saving = true, failed = false) }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val ok = try {
                albums.setFilters(account, current.albumId, current.filters)
                true
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Smart filters not saved", e)
                false
            }
            mutableState.update { it.copy(saving = false, failed = !ok, done = ok) }
        }
    }

    private companion object {
        const val TAG = "AlbumFilters"

        /** Nextcloud 35's Photos added the name filter; older servers fail on filters they do not know. */
        const val NAME_FILTER_MAJOR = 35
    }
}

/** "Smart filters…" of an own album (AL-6) with its view model. */
@Composable
fun AlbumFiltersRoute(albumId: Long, onDismiss: () -> Unit, viewModel: AlbumFiltersViewModel = hiltViewModel()) {
    LaunchedEffect(albumId) { viewModel.open(albumId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDismiss() }
    AlbumFiltersSheet(state, onChange = viewModel::change, onSave = viewModel::save, onDismiss = onDismiss)
}

/**
 * The smart filters of an album (AL-6, as the album's `nc:filters`): date ranges, places and, where the server knows
 * them, words in the file name. Photos of the timeline folders that match are added by the server and cannot be
 * removed from the album; with several kinds of filter a photo matches each kind.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumFiltersSheet(
    state: AlbumFiltersUiState,
    onChange: (AlbumFilters) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(true)) {
        AlbumFiltersContent(state, onChange, onSave, onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumFiltersContent(
    state: AlbumFiltersUiState,
    onChange: (AlbumFilters) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val filters = state.filters
    var pickDates by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.album_filters_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.album_filters_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.filtered > 0) {
            Text(
                pluralStringResource(R.plurals.album_filters_count, state.filtered, state.filtered),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Section(stringResource(R.string.album_filters_dates))
        Chips(filters.dateRanges.map { dateRange(it, locale) }) { index ->
            onChange(filters.copy(dateRanges = filters.dateRanges.filterIndexed { i, _ -> i != index }))
        }
        OutlinedButton(onClick = { pickDates = true }) {
            Icon(Icons.Outlined.DateRange, null, Modifier.size(18.dp))
            Text(stringResource(R.string.album_filters_add_dates), Modifier.padding(start = 8.dp))
        }
        Section(stringResource(R.string.album_filters_places))
        Chips(filters.places) { index ->
            onChange(filters.copy(places = filters.places.filterIndexed { i, _ -> i != index }))
        }
        AddText(stringResource(R.string.album_filters_add_place)) {
            onChange(filters.copy(places = filters.places + it))
        }
        if (state.names) {
            Section(stringResource(R.string.album_filters_names))
            Chips(filters.names) { index ->
                onChange(filters.copy(names = filters.names.filterIndexed { i, _ -> i != index }))
            }
            AddText(stringResource(R.string.album_filters_add_name)) {
                onChange(filters.copy(names = filters.names + it))
            }
        }
        if (state.failed) {
            Text(
                stringResource(R.string.album_filters_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.saving) CircularProgressIndicator(Modifier.size(24.dp))
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) }
            Button(onClick = onSave, enabled = !state.saving) { Text(stringResource(R.string.albums_save)) }
        }
    }
    if (pickDates) {
        DatesDialog(onDismiss = { pickDates = false }) { range ->
            pickDates = false
            onChange(filters.copy(dateRanges = filters.dateRanges + range))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

/** The values of one kind of filter, each with a button that removes it. */
@Composable
private fun Chips(values: List<String>, onRemove: (Int) -> Unit) {
    if (values.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEachIndexed { index, value ->
            val remove = stringResource(R.string.album_filters_remove, value)
            InputChip(
                selected = false,
                onClick = { onRemove(index) },
                label = { Text(value) },
                trailingIcon = {
                    Icon(Icons.Default.Close, remove, Modifier.size(InputChipDefaults.IconSize))
                },
            )
        }
    }
}

/** A field and Add for a place or a word. */
@Composable
private fun AddText(label: String, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                text.trim().takeIf { it.isNotEmpty() }?.let(onAdd)
                text = ""
            },
            enabled = text.isNotBlank(),
        ) {
            Icon(Icons.Default.Add, stringResource(R.string.album_filters_add))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatesDialog(onDismiss: () -> Unit, onPick: (AlbumFilters.DateRange) -> Unit) {
    val picker = rememberDateRangePickerState()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val start = picker.selectedStartDateMillis ?: return@TextButton
                    val end = picker.selectedEndDateMillis ?: start
                    onPick(AlbumFilters.DateRange(day(start), day(end)))
                },
                enabled = picker.selectedStartDateMillis != null,
            ) { Text(stringResource(R.string.album_filters_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.albums_cancel)) } },
    ) {
        DateRangePicker(picker, Modifier.weight(1f))
    }
}

private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** "1 Jan 2025 – 31 Jan 2025", one day alone. */
internal fun dateRange(range: AlbumFilters.DateRange, locale: Locale): String {
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    return if (range.start == range.end) {
        range.start.format(format)
    } else {
        "${range.start.format(format)} – ${range.end.format(format)}"
    }
}
