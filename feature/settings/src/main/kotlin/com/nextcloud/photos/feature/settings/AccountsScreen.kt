/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind

/** Accounts on this device: switch, add, remove (SPEC §4.3). */
@Composable
fun AccountsScreen(
    accounts: List<Account>,
    current: Account?,
    onBack: () -> Unit,
    onSwitch: (AccountId) -> Unit,
    onAdd: () -> Unit,
    onRemove: (AccountId) -> Unit,
    modifier: Modifier = Modifier,
) {
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsPage(title = stringResource(R.string.accounts_title), onBack = onBack, modifier = modifier) {
        items(accounts, key = { it.id.value }) { account ->
            val isCurrent = account.id == current?.id
            val currentLabel = stringResource(R.string.accounts_current)
            ListItem(
                headlineContent = { Text(account.displayName) },
                supportingContent = {
                    Text(
                        if (account.kind == AccountKind.SSO) {
                            account.label + " · " + stringResource(R.string.accounts_via_files)
                        } else {
                            account.label
                        },
                    )
                },
                leadingContent = {
                    if (isCurrent) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                trailingContent = {
                    TextButton(onClick = {
                        removing = account.id.value
                    }) { Text(stringResource(R.string.accounts_remove)) }
                },
                modifier = Modifier
                    .clickable { onSwitch(account.id) }
                    .semantics { if (isCurrent) contentDescription = account.displayName + ", " + currentLabel },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.accounts_add)) },
                leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onAdd),
            )
        }
    }
    val toRemove = accounts.firstOrNull { it.id.value == removing }
    if (toRemove != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.accounts_remove_title)) },
            text = { Text(stringResource(R.string.accounts_remove_message, toRemove.label)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    onRemove(toRemove.id)
                }) { Text(stringResource(R.string.accounts_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }
}

@ThemePreviews
@Composable
private fun AccountsScreenPreview() {
    val own = Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    val sso = Account(AccountId("2"), AccountKind.SSO, "https://work.example.com", "bob", "bob", "Bob", "bob@work")
    PhotosTheme { AccountsScreen(listOf(own, sso), own, onBack = {}, onSwitch = {}, onAdd = {}, onRemove = {}) }
}
