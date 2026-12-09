/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.shortcuts

/** An album the user opened, by its account and local id (which stays the same when it is renamed). */
data class RecentAlbum(val account: String, val albumId: Long)

/**
 * The most recently opened albums for the launcher's shortcuts (SPEC §7.23), newest first. Only ids are kept: the
 * shortcut takes the album's current name, and an album that is gone is left out.
 */
object RecentAlbums {
    /** How many are kept; the launcher shows only a few shortcuts in all. */
    const val MAX = 3

    /** [album] was opened: it moves to the front. */
    fun opened(recents: List<RecentAlbum>, album: RecentAlbum, max: Int = MAX): List<RecentAlbum> =
        (listOf(album) + recents.filter { it != album }).take(max)

    /** An account was removed: its albums go. */
    fun withoutAccount(recents: List<RecentAlbum>, account: String): List<RecentAlbum> =
        recents.filter { it.account != account }
}
