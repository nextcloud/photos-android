/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.backup.MediaAccess

/** Settings › Backup (SPEC §7.18.2, §7.25): the choices of the current account; status follows with §7.18.6. */
@Composable
fun BackupSettingsRoute(
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val request = rememberMediaPermissionRequest { viewModel.refreshPermission(asked = true) }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermission()
        onPauseOrDispose {}
    }
    val filesIntent = viewModel.filesAppIntent()
    BackupSettingsScreen(
        state = state,
        actions = BackupSettingsActions(
            onBack = onBack,
            onWanted = viewModel::setWanted,
            onRequestPermission = request,
            onOpenFolder = onOpenFolder,
            onFolderEnabled = viewModel::setFolderEnabled,
            onWifiOnlyVideos = viewModel::setWifiOnlyVideos,
            onWifiOnlyPhotos = viewModel::setWifiOnlyPhotos,
            onChargingOnly = viewModel::setChargingOnly,
            onUploadExisting = viewModel::setUploadExisting,
            onIncludeEdited = viewModel::setIncludeEdited,
            onOpenFiles = filesIntent?.let { intent -> { runCatching { context.startActivity(intent) } } },
        ),
        modifier = modifier,
    )
}

@Composable
fun BackupSettingsScreen(state: BackupUiState, actions: BackupSettingsActions, modifier: Modifier = Modifier) {
    BackupPage(title = stringResource(R.string.backup_title), onBack = actions.onBack, modifier = modifier) {
        if (state.managedOff) {
            item(key = "managed") { NoteCard(text = stringResource(R.string.backup_managed_off)) }
            return@BackupPage
        }
        if (!state.engineAvailable) item(key = "later") { LaterVersionNote() }
        item(key = "wanted") {
            SwitchRow(
                title = stringResource(R.string.backup_wanted),
                icon = Icons.Outlined.Backup,
                checked = state.settings.wanted,
                onChange = actions.onWanted,
            )
        }
        item(key = "permission") {
            PermissionNotes(state.permission, state.permissionAsked, onRequest = actions.onRequestPermission)
        }
        sectionHeader(R.string.backup_section_folders)
        if (state.loadingFolders) item(key = "loading") { ListItem(headlineContent = { CircularProgressIndicator() }) }
        if (!state.loadingFolders && state.permission.access != MediaAccess.NONE && state.folders.isEmpty()) {
            item(key = "none") { ListItem(headlineContent = { Text(stringResource(R.string.backup_folders_none)) }) }
        }
        items(state.folders, key = { it.key }) { row ->
            val included = row.includedIn
            ListItem(
                headlineContent = { Text(row.device.name) },
                overlineContent = { Text(row.device.relativePath.trimEnd('/')) },
                supportingContent = { Text(folderSummary(row)) },
                leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = row.settings.enabled || included != null,
                        onCheckedChange = { actions.onFolderEnabled(row.key, it) },
                        enabled = included == null,
                    )
                },
                modifier = Modifier.clickable { actions.onOpenFolder(row.key) },
            )
        }
        if (state.filesAppInstalled) {
            item(key = "files-hint") {
                NoteCard(
                    text = stringResource(R.string.backup_files_hint),
                    actions = actions.onOpenFiles?.let { open ->
                        { TextButton(onClick = open) { Text(stringResource(R.string.backup_files_open)) } }
                    },
                )
            }
        }
        sectionHeader(R.string.backup_section_options)
        item(key = "wifi-videos") {
            SwitchRow(
                stringResource(R.string.backup_wifi_only_videos),
                Icons.Outlined.Videocam,
                state.settings.wifiOnlyVideos,
                actions.onWifiOnlyVideos,
            )
        }
        item(key = "wifi-photos") {
            SwitchRow(
                stringResource(R.string.backup_wifi_only_photos),
                Icons.Outlined.Photo,
                state.settings.wifiOnlyPhotos,
                actions.onWifiOnlyPhotos,
            )
        }
        item(key = "charging") {
            SwitchRow(
                stringResource(R.string.backup_charging_only),
                Icons.Outlined.BatteryChargingFull,
                state.settings.chargingOnly,
                actions.onChargingOnly,
            )
        }
        item(key = "existing") {
            SwitchRow(
                stringResource(R.string.backup_upload_existing),
                Icons.Outlined.History,
                state.settings.uploadExisting,
                actions.onUploadExisting,
                summary = stringResource(R.string.backup_upload_existing_summary),
            )
        }
        item(key = "edited") {
            SwitchRow(
                stringResource(R.string.backup_include_edited),
                Icons.Outlined.Edit,
                state.settings.includeEdited,
                actions.onIncludeEdited,
                summary = stringResource(R.string.backup_include_edited_summary),
            )
        }
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    icon: ImageVector?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onChange,
        ),
    )
}
