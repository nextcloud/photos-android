/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * An own album of the Photos app (SPEC §7.5, as iOS §7.5 AL-1). Times are epoch seconds.
 *
 * @param id local id; stays the same when the album is renamed, also before the server has it
 * @param name the album's name, which is also its title for own albums
 * @param itemCount photos and videos in it
 * @param cover the photo shown on its card: the server's `nc:last-photo`, null for an empty album
 * @param dateStart earliest modification time of its files (the server's `nc:dateRange`)
 * @param synced false while its creation, rename or other change has not reached the server yet
 * @param availableOffline the user made it available offline (AL-8, SPEC §7.19)
 */
data class Album(
    val id: Long,
    val name: String,
    val location: String = "",
    val itemCount: Int = 0,
    val cover: AlbumCover? = null,
    val dateStart: Long? = null,
    val dateEnd: Long? = null,
    val synced: Boolean = true,
    val availableOffline: Boolean = false,
)

/** The photo on an album's card; [etag] and [blurHash] are known once the photo is in the index or the album. */
data class AlbumCover(val fileId: Long, val etag: String = "", val blurHash: String? = null)

/** Why an add to an album left out some files (AL-4): only the user's own files can be added. */
data class AlbumAddResult(val added: Int, val notOwn: Int)
