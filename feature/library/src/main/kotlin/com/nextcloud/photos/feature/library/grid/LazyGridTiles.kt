/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.nextcloud.photos.core.model.TimelineEntry

/**
 * A tile's image for [LazyTimelineGrid]: the same Coil previews with BlurHash as [TileImageLoader], as a composable.
 */
fun interface LazyGridTiles {
    @Composable
    fun Tile(entry: TimelineEntry, sizePx: Int, modifier: Modifier)
}

/**
 * Experimental, benchmark builds only (SPEC §13): when set, "All photos" is a Compose `LazyVerticalGrid` instead of
 * the RecyclerView, so that both can be measured by the same benchmarks
 * (docs/benchmarks/grid-recyclerview-vs-compose.md). Null in the app.
 */
val LocalLazyGridTiles = staticCompositionLocalOf<LazyGridTiles?> { null }
