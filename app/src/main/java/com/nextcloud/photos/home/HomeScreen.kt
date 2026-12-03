/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.account.AccountChooserBottomSheet
import com.nextcloud.android.common.ui.account.component.AccountAvatar
import com.nextcloud.android.common.ui.account.model.AccountChooserItem
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind

/**
 * Placeholder for the Library (M1). Shows the current account and the account switcher in the top bar, as the
 * account avatar in the Library's top bar will (SPEC §6.1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    current: Account,
    accounts: List<Account>,
    onSwitchAccount: (AccountId) -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    needsLogin: Boolean = false,
    onRemoveAccount: (AccountId) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onManageAccounts: () -> Unit = {},
) {
    var showAccounts by rememberSaveable { mutableStateOf(false) }
    val items = accounts.map { it.toChooserItem(isCurrent = it.id == current.id) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                    }
                    IconButton(onClick = { showAccounts = true }) {
                        AccountAvatar(current.toChooserItem(isCurrent = true))
                    }
                },
            )
        },
    ) { padding ->
        if (needsLogin) {
            NeedsLoginBanner(
                label = current.label,
                onLogIn = onAddAccount,
                onRemove = { onRemoveAccount(current.id) },
                modifier = Modifier.padding(padding),
            )
        }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp),
            ) {
                Text(current.displayName, style = MaterialTheme.typography.headlineSmall)
                Text(current.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.home_placeholder),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (showAccounts) {
        AccountChooserBottomSheet(
            accounts = items,
            onAccountSelected = {
                showAccounts = false
                onSwitchAccount(AccountId(it.id))
            },
            onDismissRequest = { showAccounts = false },
            onAddAccount = {
                showAccounts = false
                onAddAccount()
            },
            onManageAccounts = {
                showAccounts = false
                onManageAccounts()
            },
        )
    }
}

/** The server rejected this account's login (revoked app password, changed password). */
@Composable
private fun NeedsLoginBanner(label: String, onLogIn: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.needs_login_message, label),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLogIn) { Text(stringResource(R.string.needs_login_log_in)) }
                OutlinedButton(onClick = onRemove) { Text(stringResource(R.string.needs_login_remove)) }
            }
        }
    }
}

internal fun Account.toChooserItem(isCurrent: Boolean) = AccountChooserItem(
    id = id.value,
    displayName = displayName,
    userId = userId,
    serverUrl = serverUrl,
    isCurrent = isCurrent,
    isSso = kind == AccountKind.SSO,
)

@ThemePreviews
@Composable
private fun HomeScreenPreview() {
    val account = Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    PhotosTheme { HomeScreen(account, listOf(account), onSwitchAccount = {}, onAddAccount = {}, needsLogin = true) }
}
