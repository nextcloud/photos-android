/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.family.FamilyLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The family library's row in Settings: the family folder's name, or null while it is off. */
data class FamilyLibraryRow(val folderName: String?, val onOpen: () -> Unit = {})

/** The family folder of the current account, for the row in Settings (as iOS `FamilyLibrarySettingsSection`). */
@HiltViewModel
class FamilyLibraryRowViewModel @Inject constructor(accounts: AccountRepository, family: FamilyLibrary) : ViewModel() {
    val folderName: StateFlow<String?> = accounts.currentAccount.flatMapLatest { account ->
        account?.let { family.settings(it.id).map { settings -> settings.folder?.name } } ?: flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** "Family library" with the family folder or "Off"; opens its own page (SPEC §8). */
internal fun LazyListScope.familyLibrary(row: FamilyLibraryRow) {
    item(key = "family-library") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_family_library)) },
            supportingContent = { Text(stringResource(R.string.settings_family_library_summary)) },
            leadingContent = { Icon(Icons.Outlined.FamilyRestroom, contentDescription = null) },
            trailingContent = { Text(row.folderName ?: stringResource(R.string.settings_family_library_off)) },
            modifier = Modifier.clickable(onClick = row.onOpen),
        )
    }
}

/** The weekly prompts' and the family library's rows, where they are offered (SPEC §8). */
internal fun LazyListScope.extras(prompts: WeeklyPromptRow?, family: FamilyLibraryRow?) {
    prompts?.let { weeklyPrompts(it) }
    family?.let { familyLibrary(it) }
}
