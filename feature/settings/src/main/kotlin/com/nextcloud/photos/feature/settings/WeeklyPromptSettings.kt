/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.extras.WeeklyPromptConfig
import com.nextcloud.photos.core.data.extras.WeeklyPromptReminders
import com.nextcloud.photos.core.data.extras.WeeklyPromptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** The weekly prompts' switches in Settings and whether turning on the reminder was refused. */
data class WeeklyPromptRow(
    val config: WeeklyPromptConfig,
    val denied: Boolean = false,
    val onEnabled: (Boolean) -> Unit = {},
    val onReminders: (Boolean) -> Unit = {},
)

/** Settings of the weekly photo prompts (SPEC §8, as iOS `WeeklyPromptSettingsSection`). */
@HiltViewModel
class WeeklyPromptSettingsViewModel @Inject constructor(
    private val prompts: WeeklyPromptRepository,
    private val reminders: WeeklyPromptReminders,
    private val clock: Clock,
) : ViewModel() {
    private val denied = MutableStateFlow(false)

    val state: StateFlow<Pair<WeeklyPromptConfig, Boolean>> = combine(prompts.config, denied) { config, denied ->
        config to denied
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WeeklyPromptConfig() to false)

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prompts.setEnabled(enabled, clock.instant().atZone(ZoneId.systemDefault()).toLocalDate())
            reminders.reschedule()
        }
    }

    /** [granted] is false when the permission question refused it: the switch stays off and says why (as iOS). */
    fun setReminders(enabled: Boolean, granted: Boolean = true) {
        denied.value = enabled && !granted
        viewModelScope.launch {
            prompts.setReminders(enabled && granted)
            reminders.reschedule()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** "Weekly photo prompts" and, while on, "Weekend reminder" (both off by default, as iOS). */
internal fun LazyListScope.weeklyPrompts(row: WeeklyPromptRow) {
    item(key = "weekly-prompts") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_weekly_prompts)) },
            supportingContent = { Text(stringResource(R.string.settings_weekly_prompts_summary)) },
            leadingContent = { Icon(Icons.Outlined.Camera, contentDescription = null) },
            trailingContent = { Switch(checked = row.config.enabled, onCheckedChange = null) },
            modifier = Modifier.toggleable(row.config.enabled, role = Role.Switch, onValueChange = row.onEnabled),
        )
    }
    if (row.config.enabled) {
        item(key = "weekly-prompts-reminder") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_weekly_prompts_reminder)) },
                supportingContent = {
                    if (row.denied) {
                        Text(
                            stringResource(R.string.settings_notifications_denied),
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(stringResource(R.string.settings_weekly_prompts_reminder_summary))
                    }
                },
                leadingContent = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
                trailingContent = { Switch(checked = row.config.reminders, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    row.config.reminders,
                    role = Role.Switch,
                    onValueChange = row.onReminders,
                ),
            )
        }
    }
}
