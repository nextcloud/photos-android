/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import com.nextcloud.photos.core.data.albums.AlbumPhotos
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** The photos of the family slideshow and the screensaver (SPEC §9), read from the account's library. */
class TvPlaylists @Inject constructor(
    private val albums: AlbumRepository,
    private val albumPhotos: AlbumPhotos,
    private val library: LibraryRepository,
    private val settings: TvSettingsStore,
) {
    /** The family slideshow of [albumId], from where it stopped; null when the album is gone. */
    suspend fun family(account: Account, albumId: Long): TvSlideshowSource? {
        val album = albums.album(account.id, albumId).first() ?: return null
        val photos = albumPhotos.timeline(account.id, albumId).first()
        return family(album.name, photos, settings.familySeed, settings.familyPosition)
    }

    /** The screensaver: the family slideshow's album, else the favourites, else the newest photos. */
    suspend fun screensaver(account: Account, familyAlbumId: Long?): TvSlideshowSource? {
        familyAlbumId?.let { id -> family(account, id)?.let { return it } }
        val photos = library.timeline(account.id, TimelineFilter.FAVORITES).first()
            .ifEmpty { library.timeline(account.id, TimelineFilter.PHOTOS).first().take(NEWEST) }
        if (photos.isEmpty()) return null
        return family(null, photos, settings.familySeed, settings.familyPosition)
    }

    private companion object {
        /** Without favourites, the screensaver shows this many of the newest photos. */
        const val NEWEST = 500
    }
}
