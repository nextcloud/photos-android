/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/** Time zones by name (as iOS `TimePicker.name`): "Lisbon (UTC+0)", "Kolkata (UTC+5:30)". */
object TimeZones {
    private const val SECONDS_PER_HOUR = 3600
    private const val SECONDS_PER_MINUTE = 60

    /** The zones with a city, west to east, then by name. */
    val all: List<String> by lazy {
        val now = Instant.now()
        ZoneId.getAvailableZoneIds()
            .filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }
            .sortedWith(compareBy({ ZoneId.of(it).rules.getOffset(now).totalSeconds }, { it }))
    }

    fun name(id: String, at: Instant = Instant.now()): String {
        val zone = runCatching { ZoneId.of(id) }.getOrNull() ?: return id
        val city = id.substringAfterLast('/').replace('_', ' ')
        val offset = zone.rules.getOffset(at).totalSeconds
        val hours = offset / SECONDS_PER_HOUR
        val minutes = abs(offset % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val sign = if (offset < 0) "-" else "+"
        val gmt = if (minutes == 0) {
            "UTC$sign${abs(hours)}"
        } else {
            String.format(Locale.ROOT, "UTC%s%d:%02d", sign, abs(hours), minutes)
        }
        return "$city ($gmt)"
    }

    /** The zones whose name or id contains [query], ignoring case. */
    fun search(query: String): List<String> {
        val text = query.trim()
        if (text.isEmpty()) return all
        return all.filter { name(it).contains(text, ignoreCase = true) || it.contains(text, ignoreCase = true) }
    }
}

/** A searchable list of time zones. */
@Composable
internal fun TimeZonePickerDialog(selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val zones = remember(query) { TimeZones.search(query) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.organize_zone)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.organize_zone_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.fillMaxWidth().height(ZONE_LIST_HEIGHT)) {
                    items(zones, key = { it }) { zone ->
                        ListItem(
                            headlineContent = { Text(TimeZones.name(zone)) },
                            trailingContent = {
                                if (zone == selected) Icon(Icons.Default.Check, contentDescription = null)
                            },
                            modifier = Modifier.clickable { onPick(zone) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.organize_cancel)) } },
    )
}

private val ZONE_LIST_HEIGHT = 360.dp
