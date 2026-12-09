/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.feature.library.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Change Words… on a words chip (iOS `SearchChipBar`). */
@Composable
internal fun WordsDialog(words: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(words, TextRange(0, words.length))) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_words)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(text.text) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(text.text) }) { Text(stringResource(R.string.search_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_cancel)) } },
    )
}

/** Choose Dates… on a date chip (iOS: two date pickers): a range of days up to today. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChooseDatesDialog(
    chip: SearchFilter.DateRange,
    onChoose: (SearchFilter.DateRange) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = chip.start.utcMillis(),
        initialSelectedEndDateMillis = minOf(chip.endExclusive.minusDays(1), today).utcMillis(),
        initialDisplayedMonthMillis = chip.start.utcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.utcMillis()

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val startMillis = state.selectedStartDateMillis
            TextButton(enabled = startMillis != null, onClick = {
                val start = startMillis?.let(::utcDay) ?: return@TextButton
                val end = state.selectedEndDateMillis?.let(::utcDay) ?: start
                onChoose(SearchFilter.DateRange(start, end.plusDays(1)))
            }) { Text(stringResource(R.string.search_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_cancel)) } },
    ) {
        DateRangePicker(state, modifier = Modifier.weight(1f))
    }
}

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun utcDay(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
