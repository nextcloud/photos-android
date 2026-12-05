/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** Reads albums made available offline from the server before an offline pass (AL-8, SPEC §7.19). */
fun interface OfflineAlbumRefresher {
    /** Reads the album list and the content of [albumIds]; false when any of it could not be read. */
    suspend fun refresh(account: Account, albumIds: List<Long>): Boolean
}

class RepositoryOfflineAlbumRefresher @Inject constructor(private val albums: AlbumRepository) :
    OfflineAlbumRefresher {
    override suspend fun refresh(account: Account, albumIds: List<Long>): Boolean = try {
        albums.refresh(account, force = true)
        albumIds.forEach { albums.refreshContent(account, it) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        PhotosLog.w(TAG, "Offline albums could not be read", e)
        false
    }

    private companion object {
        const val TAG = "OfflineAlbums"
    }
}
