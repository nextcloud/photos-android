/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextcloud.android.common.ui.account.AccountChooser
import com.nextcloud.android.common.ui.account.model.AccountChooserItem
import com.nextcloud.android.common.ui.image.compose.NextcloudAvatar
import com.nextcloud.android.common.ui.image.model.AvatarSize
import com.nextcloud.android.common.ui.image.model.NextcloudAvatarRequest
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.domain.backup.BackupSummary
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
    /** Upload menu and transfers indicator (SPEC §7.17), before Settings. */
    uploadActions: @Composable () -> Unit = {},
    /** The backup in one line, first in the account menu (SPEC §7.18.7); null while backup is off. */
    backupSummary: BackupSummary? = null,
    onOpenBackup: () -> Unit = {},
    content: @Composable (actions: @Composable () -> Unit) -> Unit = { actions -> Placeholder(current, actions) },
) {
    var showAccounts by rememberSaveable { mutableStateOf(false) }
    val items = accounts.map { it.toChooserItem(isCurrent = it.id == current.id) }
    val actions: @Composable () -> Unit = {
        uploadActions()
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
        }
        IconButton(onClick = { showAccounts = true }) {
            BadgedBox(
                badge = {
                    // Something is not backed up yet (SPEC §7.18.7, as iOS's orange cloud on the account button).
                    if (backupSummary.needsAttention) Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                },
            ) {
                NextcloudAvatar(
                    request = NextcloudAvatarRequest(
                        current.id.value,
                        current.serverUrl,
                        current.userId,
                        AvatarSize.SMALL,
                    ),
                    displayName = current.displayName,
                    contentDescription = stringResource(R.string.accounts),
                )
            }
        }
    }
    Column(modifier.fillMaxSize()) {
        if (needsLogin) {
            NeedsLoginBanner(
                label = current.label,
                onLogIn = onAddAccount,
                onRemove = { onRemoveAccount(current.id) },
                modifier = Modifier.statusBarsPadding(),
            )
        }
        Box(Modifier.weight(1f)) { content(actions) }
    }
    if (showAccounts) {
        ModalBottomSheet(onDismissRequest = { showAccounts = false }) {
            backupSummary?.let { summary ->
                BackupSummaryRow(summary, onClick = {
                    showAccounts = false
                    onOpenBackup()
                })
                HorizontalDivider()
            }
            AccountChooser(
                accounts = items,
                onAccountSelected = {
                    showAccounts = false
                    onSwitchAccount(AccountId(it.id))
                },
                onAddAccount = {
                    showAccounts = false
                    onAddAccount()
                },
                onManageAccounts = {
                    showAccounts = false
                    onManageAccounts()
                },
                avatar = { item ->
                    NextcloudAvatar(
                        request = NextcloudAvatarRequest(item.id, item.serverUrl, item.userId, AvatarSize.SMALL),
                        displayName = item.displayName,
                        contentDescription = null,
                    )
                },
            )
        }
    }
}

/** Something is not backed up and the user may want to look (the badge on the account button). */
private val BackupSummary?.needsAttention: Boolean
    get() = this is BackupSummary.NotBackedUp || (this is BackupSummary.Stopped && count > 0)

/** "All backed up", "12 not backed up", "Backing up · 3 left" (SPEC §7.18.7); opens the backup screen. */
@Composable
private fun BackupSummaryRow(summary: BackupSummary, onClick: () -> Unit) {
    val text = when (summary) {
        BackupSummary.AllBackedUp -> stringResource(R.string.backup_summary_all)

        BackupSummary.Checking -> stringResource(R.string.backup_summary_checking)

        is BackupSummary.NotBackedUp ->
            pluralStringResource(R.plurals.backup_summary_not_backed_up, summary.count, summary.count)

        is BackupSummary.BackingUp ->
            pluralStringResource(R.plurals.backup_summary_backing_up, summary.left, summary.left)

        is BackupSummary.Stopped -> if (summary.count > 0) {
            pluralStringResource(R.plurals.backup_summary_stopped, summary.count, summary.count)
        } else {
            stringResource(R.string.backup_summary_stopped_none)
        }
    }
    val icon = when (summary) {
        BackupSummary.AllBackedUp -> Icons.Outlined.CloudDone
        is BackupSummary.BackingUp, BackupSummary.Checking -> Icons.Outlined.CloudUpload
        else -> Icons.Outlined.CloudOff
    }
    ListItem(
        headlineContent = { Text(text) },
        supportingContent = { Text(stringResource(R.string.backup_summary_open)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick).testTag(BACKUP_SUMMARY_TAG),
    )
}

/** Test tag of the account menu's backup line (emulator test). */
const val BACKUP_SUMMARY_TAG = "backup-summary"

/** Shown in previews and screenshot tests instead of the library. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Placeholder(current: Account, actions: @Composable () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }, actions = { actions() }) },
    ) { padding ->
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
