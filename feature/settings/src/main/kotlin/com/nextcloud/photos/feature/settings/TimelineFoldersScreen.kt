/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.ui.FailureBanner

@Composable
fun TimelineFoldersRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TimelineFoldersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TimelineFoldersScreen(
        state = state,
        onBack = onBack,
        onRemove = viewModel::remove,
        onAdd = viewModel::openBrowser,
        onBrowse = viewModel::browse,
        onBrowseUp = viewModel::browseUp,
        onUseBrowsed = viewModel::addBrowsed,
        onCloseBrowser = viewModel::closeBrowser,
        modifier = modifier,
    )
}

/** The folders the timeline shows (TL-7), shared with the web app; with a folder picker for adding one. */
@Composable
fun TimelineFoldersScreen(
    state: TimelineFoldersUiState,
    onBack: () -> Unit,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
    onBrowse: (String) -> Unit,
    onBrowseUp: () -> Unit,
    onUseBrowsed: () -> Unit,
    onCloseBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val browser = state.browser
    if (browser != null) {
        BackHandler { if (browser.path == "/") onCloseBrowser() else onBrowseUp() }
        FolderPicker(browser, onBrowse, onUseBrowsed, onBack = {
            if (browser.path ==
                "/"
            ) {
                onCloseBrowser()
            } else {
                onBrowseUp()
            }
        }, modifier)
        return
    }
    SettingsPage(
        title = stringResource(R.string.timeline_folders_title),
        onBack = onBack,
        modifier = modifier,
        actions = { if (state.saving) CircularProgressIndicator() },
    ) {
        item {
            Text(
                stringResource(R.string.timeline_folders_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (state.error) {
            item {
                Text(
                    stringResource(R.string.timeline_folders_error),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        items(state.folders, key = { it }) { folder ->
            ListItem(
                headlineContent = { Text(folder) },
                leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                trailingContent = {
                    if (state.folders.size > 1) {
                        TextButton(onClick = { onRemove(folder) }, enabled = !state.saving) {
                            Text(stringResource(R.string.timeline_folders_remove))
                        }
                    }
                },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.timeline_folders_add)) },
                leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                modifier = Modifier.clickable(enabled = !state.saving, onClick = onAdd),
            )
        }
    }
}

@Composable
private fun FolderPicker(
    browser: FolderBrowser,
    onBrowse: (String) -> Unit,
    onUse: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPage(
        title = if (browser.path ==
            "/"
        ) {
            stringResource(R.string.timeline_folders_all_files)
        } else {
            browser.path.substringAfterLast('/')
        },
        onBack = onBack,
        modifier = modifier,
        actions = {
            Button(onClick = onUse, enabled = browser.path != "/", modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.timeline_folders_use))
            }
        },
    ) {
        val failure = browser.failure
        if (browser.loading) {
            item { ListItem(headlineContent = { CircularProgressIndicator() }) }
        } else if (failure != null) {
            item { FailureBanner(failure, onRetry = { onBrowse(browser.path) }) }
        } else if (browser.children.isEmpty()) {
            item { ListItem(headlineContent = { Text(stringResource(R.string.timeline_folders_no_subfolders)) }) }
        }
        items(browser.children, key = { it }) { child ->
            ListItem(
                headlineContent = { Text(child.substringAfterLast('/')) },
                leadingContent = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                modifier = Modifier.clickable { onBrowse(child) },
            )
        }
    }
}

@ThemePreviews
@Composable
private fun TimelineFoldersPreview() {
    PhotosTheme {
        TimelineFoldersScreen(
            state = TimelineFoldersUiState(folders = listOf("/Photos", "/InstantUpload/Camera")),
            onBack = {},
            onRemove = {},
            onAdd = {},
            onBrowse = {},
            onBrowseUp = {},
            onUseBrowsed = {},
            onCloseBrowser = {},
        )
    }
}
