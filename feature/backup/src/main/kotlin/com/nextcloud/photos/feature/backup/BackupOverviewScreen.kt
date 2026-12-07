/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.content.res.Resources
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.backup.BackupStatusText
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.UploadError

/** The backup screen (SPEC §7.18.6), from Settings › Backup, the account menu and the Quick Settings tiles. */
@Composable
fun BackupOverviewRoute(
    onBack: () -> Unit,
    onOpenNotBackedUp: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFreeUp: () -> Unit = {},
    viewModel: BackupOverviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val request = rememberMediaPermissionRequest { viewModel.refresh() }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    BackupOverviewScreen(
        state = state,
        actions = BackupOverviewActions(
            onBack = onBack,
            onBackUpNow = viewModel::backUpNow,
            onPause = viewModel::pause,
            onResume = viewModel::resume,
            onRetry = viewModel::retry,
            onTurnOn = viewModel::turnOn,
            onRequestPermission = request,
            onOpenNotBackedUp = onOpenNotBackedUp,
            onOpenSettings = onOpenSettings,
            onOpenFolder = onOpenFolder,
            onOpenFreeUp = onOpenFreeUp,
        ),
        modifier = modifier,
    )
}

@Composable
fun BackupOverviewScreen(state: BackupOverviewState, actions: BackupOverviewActions, modifier: Modifier = Modifier) {
    BackupPage(
        title = stringResource(R.string.backup_title),
        onBack = actions.onBack,
        modifier = modifier,
        actions = {
            IconButton(onClick = actions.onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.backup_overview_settings))
            }
        },
    ) {
        if (!state.loaded) return@BackupPage
        if (state.managedOff) {
            item(key = "managed") { NoteCard(text = stringResource(R.string.backup_managed_off)) }
            return@BackupPage
        }
        if (!state.engineAvailable) item(key = "later") { LaterVersionNote() }
        item(key = "status") { StatusCard(state, actions) }
        freeUpCard(state, actions)
        if (state.on) {
            item(key = "permission") {
                PermissionNotes(state.permission, asked = false, onRequest = actions.onRequestPermission)
            }
        }
        sectionHeader(R.string.backup_overview_section_photos)
        item(key = "not-backed-up") {
            val count = state.counts.notBackedUp
            ListItem(
                headlineContent = { Text(stringResource(R.string.backup_overview_not_backed_up)) },
                supportingContent = {
                    Text(
                        if (count == 0) {
                            stringResource(R.string.backup_overview_not_backed_up_none)
                        } else {
                            pluralStringResource(R.plurals.backup_overview_items, count, count)
                        },
                    )
                },
                leadingContent = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                trailingContent = {
                    if (count > 0) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                },
                modifier = if (count > 0) Modifier.clickable(onClick = actions.onOpenNotBackedUp) else Modifier,
            )
        }
        countRow("backed-up", R.string.backup_overview_backed_up, state.counts.backedUp, Icons.Outlined.CloudDone)
        countRow("on-server", R.string.backup_overview_on_server, state.counts.onServer, Icons.Outlined.CloudSync)
        countRow("waiting", R.string.backup_overview_waiting, state.counts.waiting, Icons.Outlined.HourglassEmpty)
        countRow("failed", R.string.backup_overview_failed, state.counts.failed, Icons.Outlined.ErrorOutline)
        state.freeUp?.let { estimate -> item(key = "free-up") { FreeUpRow(estimate, actions.onOpenFreeUp) } }
        if (state.counts.skipped > 0) {
            countRow(
                "skipped",
                R.string.backup_overview_skipped,
                state.counts.skipped,
                Icons.Outlined.RemoveCircleOutline,
                summary = R.string.backup_overview_skipped_summary,
            )
        }
        if (state.failed.isNotEmpty()) {
            sectionHeader(R.string.backup_overview_section_failed)
            items(state.failed, key = { "failed-${it.rowId}" }) { item -> FailedRow(item, actions) }
        }
        sectionHeader(R.string.backup_section_folders)
        if (state.folders.isEmpty()) {
            item(key = "no-folders") {
                ListItem(headlineContent = { Text(stringResource(R.string.backup_overview_no_folders)) })
            }
        }
        items(state.folders, key = { "folder-${it.name}-${it.key}" }) { folder -> FolderRow(folder, actions) }
        item(key = "options") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.backup_overview_settings)) },
                supportingContent = { Text(stringResource(R.string.backup_overview_settings_summary)) },
                leadingContent = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                modifier = Modifier.clickable(onClick = actions.onOpenSettings),
            )
        }
    }
}

private fun LazyListScope.countRow(key: String, title: Int, count: Int, icon: ImageVector, summary: Int? = null) {
    item(key = key) {
        ListItem(
            headlineContent = { Text(stringResource(title)) },
            supportingContent = summary?.let { { Text(stringResource(it)) } },
            leadingContent = { Icon(icon, contentDescription = null) },
            trailingContent = { Text(count.toString(), style = MaterialTheme.typography.titleMedium) },
        )
    }
}

/** Where the backup stands: the status line, progress, the last and next run, and what the user can do. */
@Composable
private fun StatusCard(state: BackupOverviewState, actions: BackupOverviewActions) {
    val resources = LocalContext.current.resources
    val status = state.status
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag(STATUS_TAG),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(statusIcon(state), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    statusLine(resources, state),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            }
            if (status != null && status.phase == BackupPhase.UPLOADING) {
                val progress = status.progress
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                status.current?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (state.on) Times(state)
            Buttons(state, actions)
        }
    }
}

@Composable
private fun Times(state: BackupOverviewState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val last = state.lastRun
    Text(
        if (last == null) {
            stringResource(R.string.backup_overview_last_never)
        } else {
            stringResource(R.string.backup_overview_last, relative(last, state.now))
        },
        style = MaterialTheme.typography.bodyMedium,
        color = muted,
    )
    val next = state.nextCheck
    if (next != null && state.status?.phase?.active != true && state.status?.phase != BackupPhase.PAUSED) {
        Text(
            stringResource(R.string.backup_overview_next, relative(next, state.now)),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
        )
    }
}

@Composable
private fun Buttons(state: BackupOverviewState, actions: BackupOverviewActions) {
    val phase = state.status?.phase
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            !state.engineAvailable -> Unit

            !state.settings.wanted -> Button(onClick = actions.onTurnOn) {
                Text(stringResource(R.string.backup_overview_turn_on))
            }

            phase == BackupPhase.PAUSED -> Button(onClick = actions.onResume) {
                Text(stringResource(R.string.backup_run_resume))
            }

            phase == BackupPhase.NO_PERMISSION -> Unit

            else -> {
                Button(onClick = actions.onBackUpNow) { Text(stringResource(R.string.backup_run_now)) }
                OutlinedButton(onClick = actions.onPause) { Text(stringResource(R.string.backup_run_pause)) }
            }
        }
    }
}

private fun statusIcon(state: BackupOverviewState): ImageVector = when (state.status?.phase) {
    null, BackupPhase.OFF, BackupPhase.MANAGED_OFF, BackupPhase.NO_PERMISSION -> Icons.Outlined.CloudOff
    BackupPhase.UP_TO_DATE -> Icons.Outlined.CloudDone
    BackupPhase.UPLOADING, BackupPhase.CHECKING -> Icons.Outlined.CloudUpload
    BackupPhase.QUOTA, BackupPhase.LOGIN -> Icons.Outlined.ErrorOutline
    else -> Icons.Outlined.CloudSync
}

private fun statusLine(resources: Resources, state: BackupOverviewState): String {
    val status = state.status
    return when {
        !state.engineAvailable || !state.settings.wanted -> resources.getString(R.string.backup_overview_off)
        status == null -> resources.getString(R.string.backup_overview_off)
        else -> BackupStatusText.of(resources, status)
    }
}

@Composable
private fun FailedRow(item: BackupLedgerItem, actions: BackupOverviewActions) {
    ListItem(
        headlineContent = { Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(stringResource(failureReason(item.lastError))) },
        leadingContent = { Icon(Icons.Outlined.ErrorOutline, contentDescription = null) },
        trailingContent = {
            item.mediaStoreId?.let { id ->
                TextButton(onClick = { actions.onRetry(id) }) { Text(stringResource(R.string.backup_overview_retry)) }
            }
        },
    )
}

/** Why a file failed (SPEC §7.18.5: the ledger's `lastError`). */
fun failureReason(lastError: String?): Int = when (lastError) {
    UploadError.SOURCE_UNREADABLE.name -> R.string.backup_failed_unreadable
    UploadError.REJECTED.name -> R.string.backup_failed_rejected
    UploadError.QUOTA.name -> R.string.backup_failed_quota
    UploadError.UNAUTHORIZED.name -> R.string.backup_failed_login
    else -> R.string.backup_failed_other
}

@Composable
private fun FolderRow(folder: FolderSummary, actions: BackupOverviewActions) {
    val counts = folder.counts
    val parts = buildList {
        val safe = counts.backedUp + counts.onServer
        add(pluralStringResource(R.plurals.backup_overview_folder_safe, safe, safe))
        if (counts.notBackedUp > 0) {
            add(pluralStringResource(R.plurals.backup_overview_folder_waiting, counts.notBackedUp, counts.notBackedUp))
        }
    }
    ListItem(
        headlineContent = { Text(folder.name) },
        overlineContent = folder.remotePath.takeIf { it.isNotEmpty() }?.let {
            { Text(stringResource(R.string.backup_folder_to, it)) }
        },
        supportingContent = { Text(parts.joinToString(" · ")) },
        leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
        modifier = if (folder.key.isNotEmpty()) Modifier.clickable { actions.onOpenFolder(folder.key) } else Modifier,
    )
}

private fun LazyListScope.freeUpCard(state: BackupOverviewState, actions: BackupOverviewActions) {
    val estimate = state.freeUp ?: return
    if (estimate.worthOffering && state.status?.phase == BackupPhase.UP_TO_DATE) {
        item(key = "free-up-card") { FreeUpCard(estimate, actions.onOpenFreeUp) }
    }
}

/** "Free up 3.2 GB on this phone": offered while the backup is up to date and it is worth it (as iOS §22.1). */
@Composable
private fun FreeUpCard(estimate: FreeUpEstimate, onOpen: () -> Unit) {
    val context = LocalContext.current
    NoteCard(
        title = stringResource(R.string.free_up_card_title, Formatter.formatShortFileSize(context, estimate.bytes)),
        text = pluralStringResource(R.plurals.free_up_card_text, estimate.count, estimate.count),
        actions = { TextButton(onClick = onOpen) { Text(stringResource(R.string.free_up_card_action)) } },
        modifier = Modifier.testTag(FREE_UP_CARD_TAG),
    )
}

@Composable
private fun FreeUpRow(estimate: FreeUpEstimate, onOpen: () -> Unit) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(stringResource(R.string.free_up_row)) },
        supportingContent = {
            Text(
                if (estimate.count > 0) {
                    stringResource(
                        R.string.free_up_row_estimate,
                        Formatter.formatShortFileSize(context, estimate.bytes),
                        pluralStringResource(R.plurals.backup_overview_items, estimate.count, estimate.count),
                    )
                } else {
                    stringResource(R.string.free_up_row_summary)
                },
            )
        },
        leadingContent = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onOpen).testTag(FREE_UP_ROW_TAG),
    )
}

/** "5 minutes ago", "in 3 hours". */
private fun relative(time: Long, now: Long): String =
    DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()

/** Test tag of the status card (emulator test). */
const val STATUS_TAG = "backup-status"

/** Test tags of the free-up offers (SPEC §7.18.8). */
const val FREE_UP_CARD_TAG = "free-up-card"
const val FREE_UP_ROW_TAG = "free-up-row"
