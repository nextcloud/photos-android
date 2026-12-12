/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

/**
 * Activity in shared albums (SH-9, as iOS `SharedAlbumActivity`): neither stock nor extended Photos servers say who
 * added what, or send a notification for it. The app notices it itself: every listing of the albums is compared with
 * the stored one; an album that has more photos than before, or that was newly shared with the user, is activity.
 */
object AlbumActivityEvents {
    /**
     * An album of a listing: [key] its server name, [count] its photos; [sharedWithMe] another user shared it,
     * [sharedWithPeople] an own album shared with users or groups (a public link alone lets nobody add).
     */
    data class Listed(
        val key: String,
        val title: String,
        val owner: String?,
        val count: Int,
        val sharedWithMe: Boolean,
        val sharedWithPeople: Boolean = false,
    ) {
        val watched: Boolean get() = sharedWithMe || sharedWithPeople
    }

    /** Something new in an album: [added] photos, or a [newAlbum] shared with the user. */
    data class Event(val key: String, val title: String, val owner: String?, val added: Int, val newAlbum: Boolean)

    /**
     * What changed since the stored listing: [previous] counts by key (they include photos added in this app, so
     * those are not reported as someone else's). On the [firstListing] nothing is reported: it only becomes the
     * baseline.
     */
    fun events(previous: Map<String, Int>, current: List<Listed>, firstListing: Boolean): List<Event> {
        if (firstListing) return emptyList()
        return current.filter { it.watched }.mapNotNull { album ->
            val before = previous[album.key]
            when {
                // Own albums appear because the user made them; shared ones because someone shared them.
                before == null -> album.takeIf { it.sharedWithMe }
                    ?.let { Event(it.key, it.title, it.owner, it.count, newAlbum = true) }

                album.count > before -> Event(album.key, album.title, album.owner, album.count - before, false)

                else -> null
            }
        }
    }
}
