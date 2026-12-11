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
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.people.ContactBirthdays
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** "Birthdays from Contacts" in Settings › Privacy (SPEC §7.9, as iOS §22.3): on by default, on this device. */
data class BirthdaysRow(val enabled: Boolean, val onEnabled: (Boolean) -> Unit = {})

/** The switch's state; turning it off deletes the birthdays read and the reminders. */
@HiltViewModel
class BirthdaysRowViewModel @Inject constructor(private val birthdays: ContactBirthdays) : ViewModel() {
    val enabled: StateFlow<Boolean> =
        birthdays.enabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), true)

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch { birthdays.setEnabled(enabled) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

internal fun LazyListScope.birthdays(row: BirthdaysRow) {
    item(key = "birthdays") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_birthdays)) },
            supportingContent = { Text(stringResource(R.string.settings_birthdays_summary)) },
            leadingContent = { Icon(Icons.Outlined.Cake, contentDescription = null) },
            trailingContent = { Switch(checked = row.enabled, onCheckedChange = null) },
            modifier = Modifier.toggleable(value = row.enabled, role = Role.Switch, onValueChange = row.onEnabled),
        )
    }
}
