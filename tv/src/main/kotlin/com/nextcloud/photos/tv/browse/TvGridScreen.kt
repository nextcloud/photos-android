/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.ui.memories.MemoryText
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.home.EDGE
import com.nextcloud.photos.tv.home.PhotoCard
import com.nextcloud.photos.tv.home.TvShelf
import com.nextcloud.photos.tv.home.TvTarget
import com.nextcloud.photos.tv.search.chipLabel
import com.nextcloud.photos.tv.ui.TvMessage

/**
 * A memory, an album or a shelf's "Show all" (SPEC §9, as iOS TV-3): the title and the dates or place, then a
 * four-column grid of focusable tiles (videos with their length, favourites with a heart).
 */
@Composable
fun TvGridScreen(collection: TvCollection?, onOpen: (Long) -> Unit, header: @Composable () -> Unit = {}) {
    if (collection == null || !collection.loaded) return
    if (collection.photos.isEmpty()) {
        TvMessage(collectionTitle(collection), stringResource(R.string.tv_grid_empty))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        contentPadding = PaddingValues(horizontal = EDGE.dp, vertical = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(collectionTitle(collection), style = MaterialTheme.typography.headlineMedium)
                collectionSubtitle(collection)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                header()
            }
        }
        items(collection.photos, key = {
            it.fileId
        }) { photo -> PhotoCard(photo, fill = true) { onOpen(photo.fileId) } }
    }
}

/** The memory's or album's title, or the shelf's name. */
@Composable
fun collectionTitle(collection: TvCollection): String {
    collection.memory?.let { return memoryTitle(it) }
    collection.album?.let { return it.name }
    (collection.target as? TvTarget.Search)?.let { search ->
        return SearchFilter.decode(search.filters).orEmpty().map { chipLabel(it) }.joinToString(" · ")
    }
    val shelf = (collection.target as? TvTarget.All)?.shelf
    return stringResource(if (shelf == TvShelf.FAVORITES) R.string.tv_shelf_favorites else R.string.tv_shelf_recent)
}

/** A memory's dates, an album's place. */
@Composable
fun collectionSubtitle(collection: TvCollection): String? {
    collection.memory?.let {
        return MemoryText.dateLine(LocalResources.current, it, LocalConfiguration.current.locales[0])
    }
    return collection.album?.location?.takeIf { it.isNotBlank() }
}

private const val COLUMNS = 4
