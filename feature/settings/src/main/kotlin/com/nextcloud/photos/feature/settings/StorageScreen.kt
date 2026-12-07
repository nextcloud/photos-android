/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.offline.OfflineUsage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.OfflineQuality

@Composable
fun StorageRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenFreeUp: (() -> Unit)? = null,
    viewModel: StorageViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    StorageScreen(
        state = state,
        onBack = onBack,
        onOpenFreeUp = onOpenFreeUp,
        onPreviewLimit = viewModel::setPreviewLimit,
        onClearCache = viewModel::clearCache,
        onWifiOnly = viewModel::setWifiOnly,
        onQuality = viewModel::setQuality,
        onRemoveAllOffline = viewModel::removeAllOffline,
        modifier = modifier,
    )
}

/**
 * Settings › Storage (SPEC §7.19, as iOS): the preview cache with its limit, cached originals, "Clear cache", and what
 * the current account keeps offline with its settings and "Remove all offline files".
 */
@Composable
fun StorageScreen(
    state: StorageUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPreviewLimit: (Long) -> Unit = {},
    onClearCache: () -> Unit = {},
    onWifiOnly: (Boolean) -> Unit = {},
    onQuality: (OfflineQuality) -> Unit = {},
    onRemoveAllOffline: () -> Unit = {},
    /** "Free up space on this phone" (SPEC §7.18.8); null while backup does not run. */
    onOpenFreeUp: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val size: (Long) -> String = { Formatter.formatShortFileSize(context, it) }
    var limitDialog by rememberSaveable { mutableStateOf(false) }
    var qualityDialog by rememberSaveable { mutableStateOf(false) }
    var removeDialog by rememberSaveable { mutableStateOf(false) }
    SettingsPage(title = stringResource(R.string.storage_title), onBack = onBack, modifier = modifier) {
        sectionHeader(R.string.storage_section_cache)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_previews)) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.storage_previews_usage,
                            state.previewBytes?.let(size) ?: "…",
                            size(state.previewLimit),
                        ),
                    )
                },
                leadingContent = { Icon(Icons.Outlined.Image, contentDescription = null) },
                modifier = Modifier.clickable { limitDialog = true },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_originals)) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.storage_originals_usage,
                            state.originalsBytes?.let(size) ?: "…",
                            size(Originals.LIMIT_BYTES),
                        ),
                    )
                },
                leadingContent = { Icon(Icons.Outlined.HighQuality, contentDescription = null) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_clear_cache)) },
                supportingContent = { Text(stringResource(R.string.storage_clear_cache_summary)) },
                leadingContent = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
                trailingContent = { if (state.clearing) CircularProgressIndicator() },
                modifier = Modifier.clickable(enabled = !state.clearing, onClick = onClearCache),
            )
        }
        if (onOpenFreeUp != null) {
            sectionHeader(R.string.storage_section_device)
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_free_up)) },
                    supportingContent = { Text(stringResource(R.string.storage_free_up_summary)) },
                    leadingContent = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onOpenFreeUp),
                )
            }
        }
        sectionHeader(R.string.storage_section_offline)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_offline_items)) },
                supportingContent = { OfflineSummary(state, size) },
                leadingContent = { Icon(Icons.Outlined.OfflinePin, contentDescription = null) },
            )
        }
        items(state.albums, key = { "album-${it.id}" }) { album ->
            ListItem(
                headlineContent = { Text(album.name) },
                supportingContent = {
                    Text(
                        pluralStringResource(
                            R.plurals.storage_offline_usage,
                            album.items,
                            album.items,
                            size(album.bytes),
                        ),
                    )
                },
                leadingContent = { Icon(Icons.Outlined.PhotoAlbum, contentDescription = null) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_offline_wifi_only)) },
                supportingContent = { Text(stringResource(R.string.storage_offline_wifi_only_summary)) },
                leadingContent = { Icon(Icons.Outlined.Wifi, contentDescription = null) },
                trailingContent = { Switch(checked = state.wifiOnly, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = state.wifiOnly, role = Role.Switch, onValueChange = onWifiOnly),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_offline_quality)) },
                supportingContent = { Text(stringResource(state.quality.label())) },
                leadingContent = { Icon(Icons.Outlined.PhotoSizeSelectLarge, contentDescription = null) },
                modifier = Modifier.clickable { qualityDialog = true },
            )
        }
        if (state.offline.files > 0 || state.offline.wanted > 0) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.storage_offline_remove_all)) },
                    leadingContent = { Icon(Icons.Outlined.CloudOff, contentDescription = null) },
                    colors = ListItemDefaults.colors(
                        headlineColor = MaterialTheme.colorScheme.error,
                        leadingIconColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.clickable { removeDialog = true },
                )
            }
        }
    }
    if (limitDialog) {
        ChoiceDialog(
            title = R.string.storage_previews_limit,
            options = AppSettings.PREVIEW_CACHE_LIMITS,
            selected = state.previewLimit,
            label = { size(it) },
            onSelected = {
                limitDialog = false
                onPreviewLimit(it)
            },
            onDismiss = { limitDialog = false },
        )
    }
    if (qualityDialog) {
        ChoiceDialog(
            title = R.string.storage_offline_quality,
            options = OfflineQuality.entries,
            selected = state.quality,
            label = { stringResource(it.label()) },
            onSelected = {
                qualityDialog = false
                onQuality(it)
            },
            onDismiss = { qualityDialog = false },
        )
    }
    if (removeDialog) {
        AlertDialog(
            onDismissRequest = { removeDialog = false },
            title = { Text(stringResource(R.string.storage_offline_remove_all_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.storage_offline_remove_all_message,
                        state.offline.files,
                        state.offline.files,
                        size(state.offline.bytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removeDialog = false
                    onRemoveAllOffline()
                }) { Text(stringResource(R.string.storage_offline_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removeDialog = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }
}

/** "12 items · 340 MB" and what the downloads are doing, or where the offline items will appear. */
@Composable
private fun OfflineSummary(state: StorageUiState, size: (Long) -> String) {
    val usage = state.offline
    if (usage.wanted == 0 && usage.files == 0) {
        Text(stringResource(R.string.storage_offline_none))
        return
    }
    Column {
        Text(pluralStringResource(R.plurals.storage_offline_usage, usage.wanted, usage.wanted, size(usage.bytes)))
        val status = when (val current = state.status) {
            OfflineStatus.UpToDate -> stringResource(R.string.storage_offline_up_to_date)

            is OfflineStatus.Downloading ->
                stringResource(R.string.storage_offline_downloading, current.done + 1, current.total)

            is OfflineStatus.WaitingForWifi ->
                pluralStringResource(R.plurals.storage_offline_waiting_wifi, current.count, current.count)

            is OfflineStatus.Waiting ->
                pluralStringResource(R.plurals.storage_offline_waiting, current.count, current.count)
        }
        Text(status)
    }
}

private fun OfflineQuality.label() = when (this) {
    OfflineQuality.ORIGINALS -> R.string.storage_offline_quality_originals
    OfflineQuality.LARGE_PREVIEWS -> R.string.storage_offline_quality_previews
}

@Preview
@Composable
private fun StorageScreenPreview() {
    PhotosTheme {
        StorageScreen(
            state = StorageUiState(
                previewBytes = 420_000_000,
                originalsBytes = 80_000_000,
                offline = OfflineUsage(wanted = 42, files = 40, bytes = 1_200_000_000, pending = 2),
            ),
            onBack = {},
        )
    }
}
