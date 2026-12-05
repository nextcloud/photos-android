/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.ui.FailureBanner

/** A backup page: large collapsing title, back arrow and a list (as the settings pages). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.backup_back),
                        )
                    }
                },
                actions = { actions() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.padding(padding),
            content = content,
        )
    }
}

internal fun LazyListScope.sectionHeader(title: Int) {
    item(key = "header-$title") {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        )
    }
}

/** A note card: icon, text, and optional buttons below. */
@Composable
internal fun NoteCard(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            actions?.let { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { it() } }
        }
    }
}

/** "Backup will start in a later version" while the engine is not in (SPEC §7.18, M3 in steps). */
@Composable
internal fun LaterVersionNote(modifier: Modifier = Modifier) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.backup_later_version)) },
        leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
        modifier = modifier,
    )
}

/** Asks for the media permissions; [onResult] runs after the system dialog. */
@Composable
internal fun rememberMediaPermissionRequest(onResult: () -> Unit): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    return remember(launcher) { { launcher.launch(MediaPermissions.requested().toTypedArray()) } }
}

/** The app's page in the system settings, where a refused permission can be allowed. */
internal fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/**
 * What the permission state means for backup, with the actions to change it (SPEC §7.18.1): partial access is
 * explained with "Allow all photos" / "Select more photos", a refusal offers the system settings.
 */
@Composable
internal fun PermissionNotes(
    permission: MediaPermissionState,
    asked: Boolean,
    onRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onContinueWithSelected: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    when (permission.access) {
        MediaAccess.PARTIAL -> NoteCard(
            title = stringResource(R.string.backup_permission_partial_title),
            text = stringResource(R.string.backup_permission_partial_message),
            modifier = modifier,
        ) {
            Button(onClick = onRequest) { Text(stringResource(R.string.backup_permission_allow_all)) }
            OutlinedButton(onClick = onRequest) { Text(stringResource(R.string.backup_permission_select_more)) }
            onContinueWithSelected?.let {
                TextButton(onClick = it) { Text(stringResource(R.string.backup_permission_continue_selected)) }
            }
        }

        MediaAccess.NONE -> NoteCard(
            title = stringResource(
                if (asked) R.string.backup_permission_denied_title else R.string.backup_permission_title,
            ),
            text = stringResource(
                if (asked) R.string.backup_permission_denied_message else R.string.backup_permission_message,
            ),
            modifier = modifier,
        ) {
            Button(onClick = onRequest) {
                Text(
                    stringResource(
                        if (asked) R.string.backup_permission_try_again else R.string.backup_permission_allow,
                    ),
                )
            }
            if (asked) {
                OutlinedButton(onClick = { openAppSettings(context) }) {
                    Text(stringResource(R.string.backup_permission_open_settings))
                }
            }
        }

        MediaAccess.FULL -> if (!permission.location) {
            NoteCard(text = stringResource(R.string.backup_permission_location_off), modifier = modifier) {
                TextButton(onClick = onRequest) { Text(stringResource(R.string.backup_permission_allow)) }
            }
        }
    }
}

@Composable
internal fun DateSubfolders.label(): String = stringResource(
    when (this) {
        DateSubfolders.NONE -> R.string.backup_date_none
        DateSubfolders.YEAR -> R.string.backup_date_year
        DateSubfolders.YEAR_MONTH -> R.string.backup_date_year_month
        DateSubfolders.YEAR_MONTH_DAY -> R.string.backup_date_year_month_day
    },
)

/** Picks a server folder for a device folder, starting at the files root. */
@Composable
internal fun RemoteFolderPickerPage(
    picker: RemoteFolderPicker,
    onBrowse: (String) -> Unit,
    onUse: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val root = picker.path == "/"
    BackupPage(
        title = if (root) stringResource(R.string.backup_picker_root) else picker.path.substringAfterLast('/'),
        onBack = onBack,
        modifier = modifier,
        actions = {
            Button(onClick = onUse, enabled = !root, modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.backup_picker_use))
            }
        },
    ) {
        val failure = picker.failure
        when {
            picker.loading -> item { ListItem(headlineContent = { CircularProgressIndicator() }) }

            failure != null -> item { FailureBanner(failure, onRetry = { onBrowse(picker.path) }) }

            picker.children.isEmpty() -> item {
                ListItem(headlineContent = { Text(stringResource(R.string.backup_picker_no_subfolders)) })
            }
        }
        items(picker.children, key = { it }) { child ->
            ListItem(
                headlineContent = { Text(child.substringAfterLast('/')) },
                leadingContent = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                modifier = Modifier.clickable { onBrowse(child) },
            )
        }
    }
}
