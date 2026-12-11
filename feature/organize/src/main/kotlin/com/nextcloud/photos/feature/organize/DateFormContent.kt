/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.timeline.Capture
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The date tab (SPEC §7.16, as iOS `DateFixForm`). */
internal fun LazyListScope.dateForm(state: MetadataEditUiState, onDate: (DateForm) -> Unit) {
    val form = state.date
    heading("clock", R.string.organize_camera_clock)
    item(key = "mode") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            SegmentedButton(
                selected = !form.setFirst,
                onClick = { onDate(form.copy(setFirst = false)) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text(stringResource(R.string.organize_shift_by)) }
            SegmentedButton(
                selected = form.setFirst,
                onClick = { onDate(form.copy(setFirst = true)) },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text(stringResource(R.string.organize_set_first)) }
        }
    }
    if (form.setFirst) {
        item(key = "first") { FirstPhotoTime(form, onDate) }
    } else {
        item(key = "days") {
            Stepper(R.string.organize_days, form.days, DateForm.MAX_DAYS) { onDate(form.copy(days = it)) }
        }
        item(key = "hours") {
            Stepper(R.string.organize_hours, form.hours, DateForm.MAX_HOURS) { onDate(form.copy(hours = it)) }
        }
        item(key = "minutes") {
            Stepper(R.string.organize_minutes, form.minutes, DateForm.MAX_MINUTES) { onDate(form.copy(minutes = it)) }
        }
    }
    footer("clock-footer", R.string.organize_clock_footer)
    heading("zone", R.string.organize_zone)
    item(key = "zone-switch") { ZoneRows(form, onDate) }
    footer("zone-footer", R.string.organize_zone_footer)
    heading("preview", R.string.organize_preview)
    val shown = state.photos.take(PREVIEW_ROWS)
    items(shown, key = { "photo-${it.item.fileId}" }) { photo -> DatePreviewRow(state, photo) }
    if (state.photos.size > PREVIEW_ROWS) {
        item(key = "more") { MoreRow(state.photos.size - PREVIEW_ROWS) }
    }
}

@Composable
internal fun MoreRow(count: Int) {
    Text(
        pluralStringResource(R.plurals.organize_and_more, count, count),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** − value + for days, hours or minutes; the value goes from [min] (default -[max]) to [max]. */
@Composable
internal fun Stepper(label: Int, value: Int, max: Int, min: Int = -max, onValue: (Int) -> Unit) {
    val name = stringResource(label)
    ListItem(
        headlineContent = { Text(name) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onValue((value - 1).coerceAtLeast(min)) }, enabled = value > min) {
                    Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.organize_decrease, name))
                }
                Text(
                    if (value > 0 && min < 0) "+$value" else value.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = STEPPER_VALUE_WIDTH),
                )
                IconButton(onClick = { onValue((value + 1).coerceAtMost(max)) }, enabled = value < max) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.organize_increase, name))
                }
            }
        },
    )
}

/** The date and time the first photo gets, each opening its picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FirstPhotoTime(form: DateForm, onDate: (DateForm) -> Unit) {
    val first = form.first ?: return
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.organize_first_date, DATE.format(first)))
        }
        OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.organize_first_time, TIME.format(first)))
        }
    }
    if (pickDate) {
        val picker = rememberDatePickerState(first.toLocalDate().atStartOfDay().toEpochSecond(ZoneOffset.UTC) * MILLIS)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    picker.selectedDateMillis?.let { millis ->
                        val day = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()
                        onDate(form.copy(first = LocalDateTime.of(day, first.toLocalTime())))
                    }
                }) { Text(stringResource(R.string.organize_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.organize_cancel)) }
            },
        ) { DatePicker(picker) }
    }
    if (pickTime) {
        val picker = rememberTimePickerState(first.hour, first.minute)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    pickTime = false
                    onDate(
                        form.copy(
                            first = LocalDateTime.of(first.toLocalDate(), LocalTime.of(picker.hour, picker.minute)),
                        ),
                    )
                }) { Text(stringResource(R.string.organize_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickTime = false }) { Text(stringResource(R.string.organize_cancel)) }
            },
            text = { TimePicker(picker) },
        )
    }
}

/** "Taken in another time zone" and, when on, the zone (a tap opens the zone list). */
@Composable
private fun ZoneRows(form: DateForm, onDate: (DateForm) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column {
        ListItem(
            headlineContent = { Text(stringResource(R.string.organize_other_zone)) },
            trailingContent = {
                Switch(
                    checked = form.zone != null,
                    onCheckedChange = { on -> onDate(form.copy(zone = if (on) ZoneId.systemDefault().id else null)) },
                )
            },
        )
        form.zone?.let { zone ->
            ListItem(
                headlineContent = { Text(stringResource(R.string.organize_zone)) },
                supportingContent = { Text(TimeZones.name(zone)) },
                modifier = Modifier.clickable { picking = true },
            )
        }
    }
    if (picking) {
        TimeZonePickerDialog(
            selected = form.zone,
            onPick = {
                picking = false
                onDate(form.copy(zone = it))
            },
            onDismiss = { picking = false },
        )
    }
}

/** A photo with its capture time now and, struck through, after the change. */
@Composable
private fun DatePreviewRow(state: MetadataEditUiState, photo: EditablePhoto) {
    val (before, after) = state.preview(photo)
    val changes = photo.problem == null && after != null
    ListItem(
        headlineContent = { Text(photo.item.name, maxLines = 1) },
        supportingContent = {
            Column {
                Text(
                    formatCapture(before, state.deviceZone),
                    textDecoration = if (changes) TextDecoration.LineThrough else null,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (changes && after != null) Text(formatCapture(after, state.deviceZone))
                photo.problem?.let { Text(stringResource(it.label()), color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}

/** Date and time where the photo was taken ("… (UTC+02:00)"), else in [device]. */
internal fun formatCapture(capture: Capture, device: ZoneId): String {
    val offset = capture.offset
    val instant = Instant.ofEpochSecond(capture.instant)
    if (offset == null) return CAPTURE.format(instant.atZone(device))
    val zone = ZoneOffset.ofTotalSeconds(offset)
    return CAPTURE.format(instant.atOffset(zone)) + " (UTC" + zone.id.replace("Z", "+00:00") + ")"
}

private val CAPTURE: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
private val DATE: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private const val PREVIEW_ROWS = 30
private const val MILLIS = 1000L
private val STEPPER_VALUE_WIDTH = 48.dp
