/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.feature.library.describe
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The Search tab (SPEC §6.1). */
@Composable
fun SearchRoute(
    images: TileImageLoader,
    onOpenPhoto: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SearchScreen(state, images, viewModel::setQuery, onOpenPhoto, modifier)
}

@Composable
fun SearchScreen(
    state: SearchUiState,
    images: TileImageLoader,
    onQuery: (String) -> Unit,
    onOpenPhoto: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_clear))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        if (!state.online) OfflineBanner()
        when {
            state.query.isBlank() -> StateMessage(
                icon = Icons.Outlined.Search,
                title = stringResource(R.string.search_hint),
                message = stringResource(R.string.search_intro),
            )

            state.noResults -> StateMessage(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.search_no_results, state.query.trim()),
                message = stringResource(R.string.search_no_results_message),
                action = StateAction(stringResource(R.string.search_clear)) { onQuery("") },
            )

            else -> {
                val resources = LocalResources.current
                val dates = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG) }
                TimelineGrid(
                    items = state.results,
                    columns = SEARCH_COLUMNS,
                    images = images,
                    onColumnsChange = {},
                    onPhotoClick = { onOpenPhoto(it.entry.fileId) },
                    describe = { photo -> describe(photo, resources, dates) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private const val SEARCH_COLUMNS = 4
