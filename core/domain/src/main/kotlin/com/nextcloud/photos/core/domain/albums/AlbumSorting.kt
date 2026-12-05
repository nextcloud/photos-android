/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import java.text.Collator
import java.util.Locale

/** The album list's orders (AL-1, as iOS `AlbumsScreen`). */
object AlbumSorting {
    /** The orders offered: "Recently changed" only where the server reports when albums changed. */
    fun choices(hasLastModified: Boolean): List<AlbumSortOrder> =
        AlbumSortOrder.entries.filter { it != AlbumSortOrder.RECENT || hasLastModified }

    /** Without album modification times, "Recently changed" sorts by the date of the photos. */
    fun effective(order: AlbumSortOrder, hasLastModified: Boolean): AlbumSortOrder =
        if (order == AlbumSortOrder.RECENT && !hasLastModified) AlbumSortOrder.DATE else order

    /**
     * [albums] in [order]: by name (the device's language, ignoring case and accents); by the date of the newest photo,
     * newest first; or by when the album changed, falling back to its newest photo. Albums without a date go last,
     * ties by name.
     */
    fun sorted(
        albums: List<Album>,
        order: AlbumSortOrder,
        hasLastModified: Boolean,
        locale: Locale = Locale.getDefault(),
    ): List<Album> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        val byName = Comparator<Album> { a, b -> collator.compare(a.name, b.name) }
        return when (effective(order, hasLastModified)) {
            AlbumSortOrder.NAME -> albums.sortedWith(byName.thenBy { it.id })
            AlbumSortOrder.DATE -> albums.sortedWith(newestFirst(byName) { it.dateEnd })
            AlbumSortOrder.RECENT -> albums.sortedWith(newestFirst(byName) { it.lastModified ?: it.dateEnd })
        }
    }

    /** An album's photos, given newest first (the timeline's order), in [order] (AL-2). */
    fun <T> photos(newestFirst: List<T>, order: AlbumPhotosSortOrder): List<T> = when (order) {
        AlbumPhotosSortOrder.NEWEST -> newestFirst
        AlbumPhotosSortOrder.OLDEST -> newestFirst.asReversed()
    }

    private fun newestFirst(byName: Comparator<Album>, time: (Album) -> Long?): Comparator<Album> =
        compareBy<Album> { time(it) == null }
            .thenByDescending { time(it) }
            .then(byName)
            .thenBy { it.id }
}
