/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val MINUTES_PER_HOUR = 60

/** Settings › Notifications › Photo of the day (SPEC §8, as iOS §15.8.4): off by default, a time (9:00). */
internal fun LazyListScope.photoOfTheDay(
    state: NotificationsUiState,
    onPhotoOfTheDay: (Boolean) -> Unit,
    onPickTime: () -> Unit,
) {
    val config = state.photoOfTheDay
    item(key = "photo-of-the-day") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.notifications_photo_of_the_day)) },
            supportingContent = {
                Text(
                    if (state.photoOfTheDayDenied) {
                        stringResource(R.string.notifications_photo_of_the_day_denied)
                    } else {
                        stringResource(R.string.notifications_photo_of_the_day_summary)
                    },
                    color = if (state.photoOfTheDayDenied) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
            },
            leadingContent = { Icon(Icons.Outlined.WbSunny, contentDescription = null) },
            trailingContent = { Switch(checked = config.enabled, onCheckedChange = null) },
            modifier = Modifier.toggleable(value = config.enabled, role = Role.Switch, onValueChange = onPhotoOfTheDay),
        )
    }
    if (config.enabled) {
        item(key = "photo-of-the-day-time") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.notifications_photo_of_the_day_time)) },
                supportingContent = { Text(timeText(config.minutes)) },
                leadingContent = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onPickTime),
            )
        }
    }
}

@Composable
private fun timeText(minutes: Int): String {
    val time = LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    return time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoOfTheDayTimeDialog(minutes: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val picker = rememberTimePickerState(
        minutes / MINUTES_PER_HOUR,
        minutes % MINUTES_PER_HOUR,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(picker.hour * MINUTES_PER_HOUR + picker.minute) }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
        text = { TimePicker(picker) },
    )
}
