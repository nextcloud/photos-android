/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.ServerFeatures

/** What the current account's server offers (SPEC §5.2, Settings › Advanced). */
@Composable
fun ServerInfoScreen(
    features: ServerFeatures?,
    refreshing: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPage(
        title = stringResource(R.string.server_info_title),
        onBack = onBack,
        modifier = modifier,
        actions = {
            if (refreshing) {
                CircularProgressIndicator()
            } else {
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.server_info_check_again)) }
            }
        },
    ) {
        if (features == null) {
            item { ListItem(headlineContent = { Text(stringResource(R.string.server_info_not_detected)) }) }
            return@SettingsPage
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.server_info_version, features.serverVersion)) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.server_info_source_folders,
                            features.photos.sourceFolders.joinToString(),
                        ) +
                            "\n" + stringResource(R.string.server_info_upload_folder, features.photos.uploadFolder),
                    )
                },
            )
        }
        val rows = listOf(
            R.string.server_info_photos_dav to features.photosDav,
            R.string.server_info_places to features.places,
            R.string.server_info_trashbin to features.trashbin,
            R.string.server_info_systemtags to features.systemTags,
            R.string.server_info_recognize to features.recognize,
            R.string.server_info_public_links to features.publicLinks,
            R.string.server_info_notifications to features.notifications,
            R.string.server_info_timeline_days to features.timelineDays,
            R.string.server_info_unified_search to features.unifiedSearchPhotos,
        )
        rows.forEach { (label, available) ->
            item(key = label) { FeatureRow(label, available) }
        }
    }
}

@Composable
private fun FeatureRow(label: Int, available: Boolean) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        supportingContent = {
            Text(stringResource(if (available) R.string.server_info_available else R.string.server_info_missing))
        },
        leadingContent = {
            if (available) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null)
            }
        },
    )
}

@ThemePreviews
@Composable
private fun ServerInfoPreview() {
    PhotosTheme {
        ServerInfoScreen(
            features = ServerFeatures(serverVersion = "33.0.11", photosDav = true, trashbin = true, systemTags = true),
            refreshing = false,
            onBack = {},
            onRefresh = {},
        )
    }
}
