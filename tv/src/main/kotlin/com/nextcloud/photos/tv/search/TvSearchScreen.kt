/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.ui.ratingChipLabel
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.home.EDGE
import com.nextcloud.photos.tv.home.PhotoCard

/**
 * The TV's search tab (SPEC §9): a field for the remote's keyboard or the voice input of the TV's keyboard, the
 * phone's suggestions as buttons (a sentence as one row of chips first), the chips searched for (a press takes one
 * away), and the results as a four-column grid that opens the viewer. Before anything is typed: Favourites, Videos,
 * Photos and the recent searches.
 */
@Composable
fun TvSearchScreen(state: TvSearchUiState, actions: TvSearchActions) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        contentPadding = PaddingValues(horizontal = EDGE.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        line("field") { Field(state, actions) }
        when {
            state.query.isNotBlank() -> suggestions(state, actions)
            state.filters.isEmpty() -> start(state, actions)
            else -> results(state, actions)
        }
    }
}

private fun LazyGridScope.line(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Field(state: TvSearchUiState, actions: TvSearchActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQueryChange,
            label = { androidx.compose.material3.Text(stringResource(R.string.tv_search_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.onCommit() }),
            modifier = Modifier.width(FIELD_WIDTH.dp),
        )
        if (state.filters.isNotEmpty()) {
            // Room for the focused button's growth, which the row would cut off.
            LazyRow(
                contentPadding = PaddingValues(horizontal = FOCUS_ROOM.dp, vertical = FOCUS_ROOM.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.filters, key = { it.key }) { chip ->
                    val label = chipLabel(chip)
                    val description = stringResource(R.string.tv_search_remove_chip, label)
                    OutlinedButton(
                        onClick = { actions.onRemove(chip) },
                        modifier = Modifier.semantics { contentDescription = description },
                    ) { Text("$label  ✕") }
                }
                item { OutlinedButton(onClick = actions.onClear) { Text(stringResource(R.string.tv_search_clear)) } }
            }
        }
    }
}

/** While typing: the sentence as chips, then the suggestions; a press adds them. */
private fun LazyGridScope.suggestions(state: TvSearchUiState, actions: TvSearchActions) {
    line("suggestions") {
        ChipRow(stringResource(R.string.tv_search_suggestions)) {
            if (state.understood.isNotEmpty()) {
                item(key = "understood") {
                    val labels = state.understood.map { chipLabel(it) }
                    Button(onClick = { actions.onAdd(state.understood) }) { Text(labels.joinToString(" · ")) }
                }
            }
            items(state.suggestions, key = { it.key }) { chip ->
                OutlinedButton(onClick = { actions.onAdd(listOf(chip)) }) { Text(chipLabel(chip)) }
            }
        }
    }
}

/** Before anything is searched: the quick chips and the recent searches. */
private fun LazyGridScope.start(state: TvSearchUiState, actions: TvSearchActions) {
    line("quick") {
        ChipRow(stringResource(R.string.tv_search_try)) {
            items(listOf(SearchFilter.Favorites, SearchFilter.Videos, SearchFilter.Photos), key = { it.key }) { chip ->
                OutlinedButton(onClick = { actions.onAdd(listOf(chip)) }) { Text(chipLabel(chip)) }
            }
        }
    }
    if (state.recents.isNotEmpty()) {
        line("recents") {
            ChipRow(stringResource(R.string.tv_search_recent)) {
                items(state.recents, key = { search -> search.joinToString { it.key } }) { search ->
                    val labels = search.map { chipLabel(it) }
                    OutlinedButton(onClick = { actions.onSearch(search) }) { Text(labels.joinToString(" · ")) }
                }
            }
        }
    }
}

private fun LazyGridScope.results(state: TvSearchUiState, actions: TvSearchActions) {
    if (!state.searched) return
    line("count") {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            val count = state.results.size
            Text(
                if (count == 0) {
                    stringResource(R.string.tv_search_none)
                } else {
                    pluralStringResource(R.plurals.tv_search_count, count, count)
                },
                style = MaterialTheme.typography.titleLarge,
            )
            if (state.results.any { it.kind != MediaKind.VIDEO }) {
                OutlinedButton(onClick = { actions.onPlay(state.filters) }) {
                    Text(stringResource(R.string.tv_play_slideshow))
                }
            }
        }
    }
    items(state.results, key = { it.fileId }) { photo ->
        PhotoCard(photo, fill = true) { actions.onOpen(state.filters, photo.fileId) }
    }
}

@Composable
private fun ChipRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        LazyRow(
            contentPadding = PaddingValues(horizontal = FOCUS_ROOM.dp, vertical = FOCUS_ROOM.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** A chip's words, as the phone's search shows them. */
@Composable
fun chipLabel(chip: SearchFilter): String = when (chip) {
    is SearchFilter.Text -> chip.text
    is SearchFilter.Place -> chip.name
    is SearchFilter.Person -> chip.name
    is SearchFilter.Tag -> chip.name
    is SearchFilter.Album -> chip.title
    is SearchFilter.DateRange -> SearchDates.label(chip, LocalConfiguration.current.locales[0])
    SearchFilter.Favorites -> stringResource(R.string.tv_search_chip_favorites)
    SearchFilter.Videos -> stringResource(R.string.tv_search_chip_videos)
    SearchFilter.Photos -> stringResource(R.string.tv_search_chip_photos)
    is SearchFilter.Rating -> ratingChipLabel(LocalResources.current, chip.stars)
    is SearchFilter.Camera -> chip.name
    is SearchFilter.Lens -> chip.name
}

private const val COLUMNS = 4
private const val FIELD_WIDTH = 420
private const val FOCUS_ROOM = 8
