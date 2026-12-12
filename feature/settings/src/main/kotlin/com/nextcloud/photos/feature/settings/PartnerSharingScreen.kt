/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.ui.FailureBanner

/**
 * Settings › Partner sharing (SH-8).
 *
 * @param onShareFolder "Share via Nextcloud" (SH-7) for a folder by its file id and name; null where the server has
 *   no Sharing API, then "Share my photos with a partner…" is not offered
 */
@Composable
fun PartnerSharingRoute(
    onBack: () -> Unit,
    onShareFolder: ((Long, String) -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: PartnerSharingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.shareOwn) {
        val (fileId, name) = state.shareOwn ?: return@LaunchedEffect
        viewModel.shareOwnShown()
        onShareFolder?.invoke(fileId, name)
    }
    PartnerSharingScreen(
        state = state,
        onBack = onBack,
        onIncluded = viewModel::setIncluded,
        onRemove = viewModel::remove,
        onShownInLibrary = viewModel::setShownInLibrary,
        onShareOwn = viewModel::shareOwn.takeIf { onShareFolder != null && state.canShareOwn },
        onRetry = viewModel::load,
        modifier = modifier,
    )
}

/** Partner sharing's row in Settings (SH-8): folders others shared with the user, in the Library; null: none. */
internal fun LazyListScope.partnerSharing(onOpen: (() -> Unit)?) {
    if (onOpen == null) return
    item(key = "partner-sharing") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_partner_sharing)) },
            supportingContent = { Text(stringResource(R.string.settings_partner_sharing_summary)) },
            leadingContent = { Icon(Icons.Outlined.Group, contentDescription = null) },
            modifier = Modifier.clickable(onClick = onOpen),
        )
    }
}

/**
 * Partner sharing, as iOS `PartnerSharingSection`: the folders others shared with the user, each with a switch that
 * adds its photos to the Library (marked with a badge); folders no longer shared, to remove; "Show partner photos in
 * the library"; and "Share my photos with a partner…". Only this device shows them.
 */
@Composable
fun PartnerSharingScreen(
    state: PartnerSharingUiState,
    onBack: () -> Unit,
    onIncluded: (ReceivedShare, Boolean) -> Unit,
    onRemove: (PartnerFolder) -> Unit,
    onShownInLibrary: (Boolean) -> Unit,
    onShareOwn: (() -> Unit)?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPage(title = stringResource(R.string.partner_sharing_title), onBack = onBack, modifier = modifier) {
        if (state.working || !state.loaded) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.failure?.let { failure -> item { FailureBanner(failure, onRetry) } }
        sectionHeader(R.string.partner_sharing_shared_with_you)
        if (state.nothingShared) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.partner_sharing_none)) },
                    leadingContent = { Icon(Icons.Outlined.FolderShared, contentDescription = null) },
                )
            }
        }
        items(state.candidates, key = { "share:${it.path}" }) { share ->
            val included = state.isIncluded(share)
            ListItem(
                headlineContent = { Text(share.ownerDisplayName) },
                supportingContent = { Text(share.path) },
                leadingContent = { Icon(Icons.Outlined.Group, contentDescription = null) },
                trailingContent = { Switch(checked = included, onCheckedChange = null, enabled = !state.working) },
                modifier = Modifier.toggleable(
                    value = included,
                    enabled = !state.working,
                    role = Role.Switch,
                    onValueChange = { onIncluded(share, it) },
                ),
            )
        }
        items(state.stale, key = { "stale:${it.path}" }) { folder ->
            ListItem(
                headlineContent = { Text(folder.ownerDisplayName) },
                supportingContent = { Text(stringResource(R.string.partner_sharing_stale, folder.path)) },
                leadingContent = { Icon(Icons.Outlined.FolderShared, contentDescription = null) },
                trailingContent = {
                    TextButton(onClick = { onRemove(folder) }, enabled = !state.working) {
                        Text(stringResource(R.string.partner_sharing_remove))
                    }
                },
            )
        }
        if (state.settings.folders.isNotEmpty()) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.partner_sharing_show_in_library)) },
                    leadingContent = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                    trailingContent = { Switch(checked = state.settings.showInLibrary, onCheckedChange = null) },
                    modifier = Modifier.toggleable(
                        value = state.settings.showInLibrary,
                        role = Role.Switch,
                        onValueChange = onShownInLibrary,
                    ),
                )
            }
        }
        onShareOwn?.let { share ->
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.partner_sharing_share_own)) },
                    leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = !state.working, onClick = share),
                )
            }
        }
        item {
            Text(
                stringResource(R.string.partner_sharing_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
