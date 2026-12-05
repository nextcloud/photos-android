/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.ui.FailureBanner

/** The upload sheet as a bottom sheet over the library (SPEC §7.17). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadSheet(state: UploadSheetState, actions: UploadSheetActions) {
    ModalBottomSheet(onDismissRequest = actions.onDismiss, sheetState = rememberModalBottomSheetState(true)) {
        UploadSheetContent(state, actions, Modifier.navigationBarsPadding())
    }
    state.browser?.let { FolderPickerDialog(it, actions) }
}

/** What is uploaded where: count, account (when there are several), folder, and Upload. */
@Composable
fun UploadSheetContent(state: UploadSheetState, actions: UploadSheetActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(
            pluralStringResource(R.plurals.upload_sheet_title, state.count, state.count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            stringResource(
                R.string.upload_sheet_photos_videos,
                pluralStringResource(R.plurals.upload_photos, state.photos, state.photos),
                pluralStringResource(R.plurals.upload_videos, state.videos, state.videos),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        val rowColors = ListItemDefaults.colors(containerColor = Color.Transparent)
        if (state.accounts.size > 1) {
            var choosing by remember { mutableStateOf(false) }
            Box {
                ListItem(
                    headlineContent = { Text(state.account.displayName) },
                    overlineContent = { Text(stringResource(R.string.upload_account)) },
                    supportingContent = { Text(state.account.label) },
                    leadingContent = { Icon(Icons.Outlined.AccountCircle, contentDescription = null) },
                    trailingContent = { Text(stringResource(R.string.upload_change)) },
                    colors = rowColors,
                    modifier = Modifier.clickable(enabled = !state.adding) { choosing = true },
                )
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    state.accounts.forEach { account ->
                        DropdownMenuItem(
                            text = { Text(account.label) },
                            onClick = {
                                choosing = false
                                actions.onAccount(account.id)
                            },
                        )
                    }
                }
            }
        }
        ListItem(
            headlineContent = { Text(folderLabel(state.folder)) },
            overlineContent = { Text(stringResource(R.string.upload_folder)) },
            leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
            trailingContent = { Text(stringResource(R.string.upload_change)) },
            colors = rowColors,
            modifier = Modifier.clickable(enabled = !state.adding, onClick = actions.onChangeFolder),
        )
        Text(
            stringResource(R.string.upload_names_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            if (state.adding) CircularProgressIndicator(Modifier.padding(end = 8.dp))
            TextButton(onClick = actions.onDismiss, enabled = !state.adding) {
                Text(stringResource(R.string.upload_cancel))
            }
            Button(onClick = actions.onUpload, enabled = !state.adding) { Text(stringResource(R.string.upload_start)) }
        }
    }
}

@Composable
private fun folderLabel(folder: String): String =
    if (folder == "/") stringResource(R.string.upload_folder_root) else folder

/** Picks the target folder, starting at the current one. */
@Composable
internal fun FolderPickerDialog(browser: FolderBrowser, actions: UploadSheetActions) {
    AlertDialog(
        onDismissRequest = actions.onCloseBrowser,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (browser.path != "/") {
                    IconButton(onClick = actions.onBrowseUp) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.upload_folder_up),
                        )
                    }
                }
                Text(folderLabel(browser.path), style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            LazyColumn(Modifier.heightIn(max = FOLDER_LIST_MAX_HEIGHT.dp)) {
                val failure = browser.failure
                when {
                    browser.loading -> item { ListItem(headlineContent = { CircularProgressIndicator() }) }

                    failure != null -> item { FailureBanner(failure, onRetry = { actions.onBrowse(browser.path) }) }

                    browser.children.isEmpty() -> item {
                        ListItem(headlineContent = { Text(stringResource(R.string.upload_no_subfolders)) })
                    }
                }
                items(browser.children, key = { it }) { child ->
                    ListItem(
                        headlineContent = { Text(child.substringAfterLast('/')) },
                        leadingContent = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                        modifier = Modifier.clickable { actions.onBrowse(child) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = actions.onUseFolder) { Text(stringResource(R.string.upload_use_folder)) }
        },
        dismissButton = {
            TextButton(onClick = actions.onCloseBrowser) { Text(stringResource(R.string.upload_cancel)) }
        },
    )
}

private const val FOLDER_LIST_MAX_HEIGHT = 360

internal val previewAccounts = listOf(
    Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice"),
    Account(AccountId("2"), AccountKind.SSO, "https://work.example.com", "alice.m", "alice.m", "Alice M", "a@work"),
)

@ThemePreviews
@Composable
private fun UploadSheetPreview() {
    PhotosTheme {
        UploadSheetContent(
            UploadSheetState(
                uris = listOf("a", "b", "c"),
                photos = 2,
                videos = 1,
                accounts = previewAccounts,
                account = previewAccounts.first(),
                folder = "/Photos",
                copy = false,
            ),
            UploadSheetActions(),
        )
    }
}
