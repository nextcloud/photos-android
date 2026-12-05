/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.model.DateSubfolders

/**
 * "Back up the photos of this phone?" after the first login, before the notification permission (SPEC §7.18.1).
 * [onFinished] closes it ("Not now", back, or "Done" after saving).
 */
@Composable
fun BackupSetupRoute(
    onFinished: () -> Unit,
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
    BackHandler { viewModel.notNow(onFinished) }
    BackupSetupScreen(
        state = state,
        actions = BackupSetupActions(
            onStart = {
                viewModel.start()
                if (state.permission.access == MediaAccess.NONE) request()
            },
            onNotNow = { viewModel.notNow(onFinished) },
            onRequestPermission = request,
            onContinueWithSelected = viewModel::continueWithSelected,
            onFolderEnabled = viewModel::setFolderEnabled,
            onUseFilesFolder = viewModel::useFilesFolder,
            onOpenFiles = filesIntent?.let { intent -> { runCatching { context.startActivity(intent) } } },
            onRetryFilesCheck = { viewModel.retryFilesCheck() },
            onSave = viewModel::saveSetup,
            onDone = onFinished,
        ),
        modifier = modifier,
    )
}

@Composable
fun BackupSetupScreen(state: BackupUiState, actions: BackupSetupActions, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MAX_WIDTH.dp).fillMaxSize()) {
                when (state.step) {
                    SetupStep.INTRO -> Intro(actions, Modifier.weight(1f))
                    SetupStep.PERMISSION -> Permission(state, actions, Modifier.weight(1f))
                    SetupStep.FOLDERS -> Folders(state, actions, Modifier.weight(1f))
                    SetupStep.DONE -> Done(actions, Modifier.weight(1f))
                }
            }
        }
    }
}

/** A centred step: icon, title, text, extra content, and the buttons at the bottom. */
@Composable
private fun CenteredStep(
    icon: @Composable () -> Unit,
    title: String,
    text: String,
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    extra: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(),
        ) {
            Spacer(Modifier.size(24.dp))
            icon()
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            extra()
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { buttons() }
    }
}

@Composable
private fun StepIcon(icon: ImageVector) {
    Icon(
        icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(ICON_SIZE.dp),
    )
}

@Composable
private fun Intro(actions: BackupSetupActions, modifier: Modifier = Modifier) {
    CenteredStep(
        icon = { StepIcon(Icons.Outlined.Backup) },
        title = stringResource(R.string.backup_offer_title),
        text = stringResource(R.string.backup_offer_message),
        modifier = modifier,
        buttons = {
            TextButton(onClick = actions.onNotNow) { Text(stringResource(R.string.backup_not_now)) }
            Button(onClick = actions.onStart) { Text(stringResource(R.string.backup_offer_start)) }
        },
    )
}

@Composable
private fun Permission(state: BackupUiState, actions: BackupSetupActions, modifier: Modifier = Modifier) {
    CenteredStep(
        icon = { StepIcon(Icons.Outlined.PhotoLibrary) },
        title = stringResource(R.string.backup_permission_title),
        text = stringResource(R.string.backup_permission_message),
        modifier = modifier,
        extra = {
            if (state.permission.access == MediaAccess.NONE && !state.permissionAsked) {
                Text(
                    stringResource(R.string.backup_permission_partial_explained),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                PermissionNotes(
                    permission = state.permission,
                    asked = state.permissionAsked,
                    onRequest = actions.onRequestPermission,
                    onContinueWithSelected = actions.onContinueWithSelected,
                )
            }
        },
        buttons = {
            TextButton(onClick = actions.onNotNow) { Text(stringResource(R.string.backup_not_now)) }
            if (state.permission.access == MediaAccess.NONE && !state.permissionAsked) {
                Button(onClick = actions.onRequestPermission) { Text(stringResource(R.string.backup_permission_allow)) }
            }
        },
    )
}

@Composable
private fun Folders(state: BackupUiState, actions: BackupSetupActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.weight(1f)) {
            item(key = "title") {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 8.dp)) {
                    Text(
                        stringResource(R.string.backup_folders_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.backup_folders_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (state.permission.access == MediaAccess.PARTIAL) {
                item(key = "partial") {
                    PermissionNotes(state.permission, state.permissionAsked, onRequest = actions.onRequestPermission)
                }
            }
            when {
                state.loadingFolders -> item(key = "loading") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.backup_folders_loading)) },
                        leadingContent = { CircularProgressIndicator(Modifier.size(PROGRESS_SIZE.dp)) },
                    )
                }

                state.folders.isEmpty() -> item(key = "none") {
                    ListItem(headlineContent = { Text(stringResource(R.string.backup_folders_none)) })
                }
            }
            items(state.folders, key = { it.key }) { row -> SetupFolderRow(row, actions) }
            if (state.filesCheckFailed) {
                item(key = "files-failed") {
                    NoteCard(text = stringResource(R.string.backup_files_check_failed)) {
                        TextButton(onClick = actions.onRetryFilesCheck) {
                            Text(stringResource(R.string.backup_permission_try_again))
                        }
                    }
                }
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
            item(key = "later") {
                Text(
                    stringResource(R.string.backup_folders_later),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            TextButton(onClick = actions.onNotNow) { Text(stringResource(R.string.backup_not_now)) }
            Button(onClick = actions.onSave, enabled = !state.loadingFolders) {
                Text(stringResource(R.string.backup_save))
            }
        }
    }
}

@Composable
private fun SetupFolderRow(row: FolderRow, actions: BackupSetupActions) {
    val included = row.includedIn
    Column {
        ListItem(
            headlineContent = { Text(row.device.name) },
            overlineContent = { Text(row.device.relativePath.trimEnd('/')) },
            supportingContent = { Text(folderSummary(row)) },
            leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
            trailingContent = {
                Switch(
                    checked = row.settings.enabled || included != null,
                    onCheckedChange = null,
                    enabled =
                        included == null,
                )
            },
            modifier = Modifier.toggleable(
                value = row.settings.enabled,
                enabled = included == null,
                role = Role.Switch,
                onValueChange = { actions.onFolderEnabled(row.key, it) },
            ),
        )
        FilesFolderNote(row, onUse = { actions.onUseFilesFolder(row.key) })
    }
}

/** Where a folder goes, or why it is not backed up on its own. */
@Composable
internal fun folderSummary(row: FolderRow): String {
    val counts = pluralStringResource(
        R.plurals.backup_folder_counts,
        row.device.photoCount + row.device.videoCount,
        row.device.photoCount + row.device.videoCount,
    )
    val where = when {
        row.includedIn != null -> stringResource(R.string.backup_folder_included, row.includedIn)
        !row.settings.enabled -> stringResource(R.string.backup_folder_off)
        else -> stringResource(R.string.backup_folder_to, row.settings.remotePath)
    }
    return "$counts · $where"
}

/** The Files app's auto upload folder of [row], with "Use the same folder" (SPEC §7.18.2). */
@Composable
internal fun FilesFolderNote(row: FolderRow, onUse: () -> Unit, modifier: Modifier = Modifier) {
    val found = row.files ?: return
    if (!row.settings.enabled && row.includedIn == null) return
    val layout = if (found.dateSubfolders == DateSubfolders.NONE) {
        found.remotePath
    } else {
        "${found.remotePath} (${found.dateSubfolders.label()})"
    }
    if (row.settings.sameAsFilesApp) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.backup_files_same)) },
            supportingContent = { Text(stringResource(R.string.backup_files_turn_off)) },
            leadingContent = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
            modifier = modifier.padding(start = 16.dp),
        )
    } else {
        NoteCard(text = stringResource(R.string.backup_files_found, layout), modifier = modifier) {
            TextButton(onClick = onUse) { Text(stringResource(R.string.backup_files_use_same)) }
        }
    }
}

@Composable
private fun Done(actions: BackupSetupActions, modifier: Modifier = Modifier) {
    CenteredStep(
        icon = { StepIcon(Icons.Outlined.CheckCircle) },
        title = stringResource(R.string.backup_done_title),
        text = stringResource(R.string.backup_later_version),
        modifier = modifier,
        extra = {
            Text(
                stringResource(R.string.backup_folders_later),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        },
        buttons = { Button(onClick = actions.onDone) { Text(stringResource(R.string.backup_done)) } },
    )
}

private const val MAX_WIDTH = 640
private const val ICON_SIZE = 72
private const val PROGRESS_SIZE = 24
