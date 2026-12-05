/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover

/** A colour per cover photo instead of a picture. */
val TestCovers = AlbumCovers { cover, modifier ->
    Box(modifier.background(COLORS[(cover.fileId % COLORS.size).toInt()]))
}

private val COLORS = listOf(Color(0xFF4E7A9B), Color(0xFFB5835A), Color(0xFF6B8E5A), Color(0xFF8C6BA8))

/** Albums as a user might have them: with photos over months, one place, one empty, one not synced yet. */
val TestAlbums = listOf(
    Album(1, "Lisbon 2025", "Lisbon", 42, AlbumCover(11), dateStart = 1_736_900_000, dateEnd = 1_742_000_000),
    Album(2, "Family", itemCount = 318, cover = AlbumCover(12), dateStart = 1_600_000_000, dateEnd = 1_760_000_000),
    Album(3, "Garden", itemCount = 7, cover = AlbumCover(13), dateStart = 1_750_000_000, dateEnd = 1_750_500_000),
    Album(4, "New album", synced = false),
)
