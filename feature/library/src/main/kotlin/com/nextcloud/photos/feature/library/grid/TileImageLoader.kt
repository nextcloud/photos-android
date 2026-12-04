/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.widget.ImageView
import com.nextcloud.photos.core.model.TimelineEntry

/**
 * Loads tile images into the grid's ImageViews (previews with BlurHash placeholders, SPEC §5.4). Provided by the app
 * (Coil 3 with android-common's Nextcloud fetcher); the grid only says what and how big.
 */
interface TileImageLoader {
    fun load(view: ImageView, entry: TimelineEntry, sizePx: Int)

    fun clear(view: ImageView)

    /** Loads nothing; tiles show their background colour. Used in previews and tests. */
    object None : TileImageLoader {
        override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) = view.setImageDrawable(null)

        override fun clear(view: ImageView) = view.setImageDrawable(null)
    }
}

/**
 * This loader, also telling [onBind] about every tile it loads: the grid's tiles on screen, whose video headers are
 * read lazily for the duration badge (SPEC §6.4).
 */
fun TileImageLoader.alsoOnBind(onBind: (TimelineEntry) -> Unit): TileImageLoader {
    val images = this
    return object : TileImageLoader by images {
        override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) {
            onBind(entry)
            images.load(view, entry, sizePx)
        }
    }
}
