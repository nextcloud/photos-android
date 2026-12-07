/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.TimelineEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * An album's photos for screens that page through them (the viewer): in the album's order, and its cover (AL-2,
 * AL-7).
 */
class AlbumPhotos @Inject constructor(
    private val library: LibraryRepository,
    private val albums: AlbumRepository,
    private val orders: AlbumSortOrders,
    private val features: ServerFeaturesRepository,
) {
    /** The album's photos in the order its grid shows them (oldest first unless the user chose otherwise). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun timeline(account: AccountId, albumId: Long): Flow<List<TimelineEntry>> =
        orders.photos(account).flatMapLatest { order -> library.albumTimeline(account, albumId, order) }

    /** Whether the album was shared with the user by someone else (SH-3). */
    fun sharedWithMe(account: AccountId, albumId: Long): Flow<Boolean> =
        albums.album(account, albumId).map { it?.sharedWithMe == true }.distinctUntilChanged()

    /** "Use as album cover": the shared covers file, and the server's cover where Photos has it. */
    suspend fun useAsCover(account: Account, albumId: Long, fileId: Long) {
        val serverCover = features.observe(account.id).first()?.albumCover == true
        albums.setCover(account, albumId, fileId, serverCover)
    }
}
