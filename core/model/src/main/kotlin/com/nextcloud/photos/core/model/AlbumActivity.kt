/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * Something new in a shared album since the user last looked (SH-9): [added] photos the app found by comparing the
 * listings, or an album [newAlbum] shared with the user by [owner]. Not seen until the album is opened.
 */
data class AlbumActivity(
    val id: Long,
    val albumId: Long,
    val title: String,
    val owner: String?,
    val added: Int,
    val newAlbum: Boolean,
    /** Epoch milliseconds. */
    val detectedAt: Long,
    /** The album's server name and whether another user shared it, for links. */
    val remoteName: String? = null,
    val sharedWithMe: Boolean = false,
)
