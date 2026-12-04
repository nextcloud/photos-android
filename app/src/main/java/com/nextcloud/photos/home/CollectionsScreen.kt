/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.ui.OfflineBanner

/**
 * The Collections tab (SPEC §6.1). M1 has the collections that come from the library itself; albums, people, places,
 * shared and utilities are added with their milestones (a missing feature is hidden, not disabled).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionsScreen(
    onOpen: (TimelineFilter) -> Unit,
    modifier: Modifier = Modifier,
    online: Boolean = true,
    actions: @Composable () -> Unit = {},
    selected: TimelineFilter? = null,
) {
    val rows = listOf(
        Row(TimelineFilter.FAVORITES, R.string.collection_favorites, Icons.Outlined.FavoriteBorder),
        Row(TimelineFilter.PHOTOS, R.string.collection_photos, Icons.Outlined.Image),
        Row(TimelineFilter.VIDEOS, R.string.collection_videos, Icons.Outlined.Videocam),
    )
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.tab_collections)) }, actions = { actions() }) },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            if (!online) item { OfflineBanner() }
            items(rows) { row ->
                ListItem(
                    headlineContent = { Text(stringResource(row.label)) },
                    leadingContent = { Icon(row.icon, contentDescription = null) },
                    // The collection open next to the list (SPEC §6.1 list-detail).
                    colors = if (row.filter == selected) {
                        ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    } else {
                        ListItemDefaults.colors()
                    },
                    modifier = Modifier.clickable { onOpen(row.filter) },
                )
            }
        }
    }
}

private data class Row(val filter: TimelineFilter, val label: Int, val icon: ImageVector)

@ThemePreviews
@Composable
private fun CollectionsPreview() {
    PhotosTheme { CollectionsScreen(onOpen = {}) }
}
