/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.backup.AutoUploadPaths
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.DateSubfolders

/** Settings of one device folder: on/off, photos/videos, server folder and date subfolders (SPEC §7.18.2). */
@Composable
fun BackupFolderRoute(
    folderKey: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BackupFolderScreen(
        state = state,
        folderKey = folderKey,
        actions = BackupFolderActions(
            onBack = onBack,
            onEnabled = { viewModel.setFolderEnabled(folderKey, it) },
            onPhotos = { viewModel.setFolderPhotos(folderKey, it) },
            onVideos = { viewModel.setFolderVideos(folderKey, it) },
            onDateSubfolders = { viewModel.setDateSubfolders(folderKey, it) },
            onChooseRemote = { viewModel.openPicker(folderKey) },
            onDefaultRemote = {
                state.folder(folderKey)?.let {
                    viewModel.setRemotePath(folderKey, BackupFolder.defaultRemotePath(it.device.name))
                }
            },
            onUseFilesFolder = { viewModel.useFilesFolder(folderKey) },
            onBrowse = { viewModel.browse(folderKey, it) },
            onBrowseUp = viewModel::browseUp,
            onUsePicked = viewModel::usePicked,
            onClosePicker = viewModel::closePicker,
        ),
        modifier = modifier,
    )
}

@Composable
fun BackupFolderScreen(
    state: BackupUiState,
    folderKey: String,
    actions: BackupFolderActions,
    modifier: Modifier = Modifier,
) {
    val picker = state.picker
    if (picker != null && picker.folderKey == folderKey) {
        val up = { if (picker.path == "/") actions.onClosePicker() else actions.onBrowseUp() }
        BackHandler(onBack = up)
        RemoteFolderPickerPage(picker, actions.onBrowse, actions.onUsePicked, onBack = up, modifier = modifier)
        return
    }
    val row = state.folder(folderKey)
    BackupPage(title = row?.device?.name.orEmpty(), onBack = actions.onBack, modifier = modifier) {
        if (row == null) {
            item(key = "missing") {
                ListItem(headlineContent = { Text(stringResource(R.string.backup_folder_not_found)) })
            }
            return@BackupPage
        }
        val folder = row.settings
        val editable = !state.managedOff
        if (!state.engineAvailable) item(key = "later") { LaterVersionNote() }
        item(key = "enabled") {
            SwitchRow(
                title = stringResource(R.string.backup_folder_enabled),
                icon = Icons.Outlined.Backup,
                checked = folder.enabled || row.includedIn != null,
                onChange = actions.onEnabled,
                summary = row.includedIn?.let { stringResource(R.string.backup_folder_included, it) }
                    ?: row.device.relativePath.trimEnd('/'),
                enabled = editable && row.includedIn == null,
            )
        }
        item(key = "photos") {
            SwitchRow(
                stringResource(R.string.backup_folder_photos),
                Icons.Outlined.Photo,
                folder.photos,
                actions.onPhotos,
                enabled = editable,
            )
        }
        item(key = "videos") {
            SwitchRow(
                stringResource(R.string.backup_folder_videos),
                Icons.Outlined.Videocam,
                folder.videos,
                actions.onVideos,
                enabled = editable,
            )
        }
        item(key = "files") { FilesFolderNote(row, onUse = actions.onUseFilesFolder) }
        item(key = "remote") {
            ListItem(
                overlineContent = { Text(stringResource(R.string.backup_folder_remote)) },
                headlineContent = { Text(folder.remotePath) },
                leadingContent = { Icon(Icons.Outlined.Cloud, contentDescription = null) },
                modifier = Modifier.clickable(enabled = editable, onClick = actions.onChooseRemote),
            )
        }
        val default = BackupFolder.defaultRemotePath(row.device.name)
        if (folder.remotePath != default && editable) {
            item(key = "default") {
                TextButton(onClick = actions.onDefaultRemote, modifier = Modifier.padding(start = 56.dp)) {
                    Text(stringResource(R.string.backup_folder_remote_default, default))
                }
            }
        }
        sectionHeader(R.string.backup_folder_date_subfolders)
        DateSubfolders.entries.forEach { rule ->
            item(key = "date-$rule") {
                ListItem(
                    headlineContent = { Text(rule.label()) },
                    leadingContent = { RadioButton(selected = folder.dateSubfolders == rule, onClick = null) },
                    modifier = Modifier.selectable(
                        selected = folder.dateSubfolders == rule,
                        enabled = editable,
                        role = Role.RadioButton,
                        onClick = { actions.onDateSubfolders(rule) },
                    ),
                )
            }
        }
        item(key = "example") {
            val example = AutoUploadPaths.remotePath(
                folder = folder,
                fileRelativePath = folder.relativePath,
                fileName = EXAMPLE_NAME,
                captureTime = state.exampleTime,
                rules = state.filenameRules,
                serverMajorVersion = state.serverMajorVersion,
            )
            Text(
                stringResource(R.string.backup_folder_example, example),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
    }
}

private const val EXAMPLE_NAME = "IMG_20261205_101500.jpg"
