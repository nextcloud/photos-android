/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.database.library.TimelineRow
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the library index of an account. The UI never waits for the network (SPEC §4.2). */
@Singleton
class LibraryRepository @Inject constructor(private val databases: LibraryDatabases) {

    fun timeline(account: AccountId, filter: TimelineFilter): Flow<List<TimelineEntry>> {
        val kind = when (filter) {
            TimelineFilter.PHOTOS -> MediaKind.IMAGE.name
            TimelineFilter.VIDEOS -> MediaKind.VIDEO.name
            TimelineFilter.ALL, TimelineFilter.FAVORITES -> null
        }
        return databases.get(account).mediaDao()
            .observeTimeline(kind, favoritesOnly = filter == TimelineFilter.FAVORITES)
            .distinctUntilChanged()
            .map { rows -> rows.map { it.toEntry() } }
    }

    fun item(account: AccountId, fileId: Long): Flow<MediaItem?> =
        databases.get(account).mediaDao().observe(fileId).map { it?.toMediaItem() }

    suspend fun items(account: AccountId, fileIds: List<Long>): List<MediaItem> =
        databases.get(account).mediaDao().getAll(fileIds).map { it.toMediaItem() }

    fun count(account: AccountId): Flow<Int> = databases.get(account).mediaDao().observeCount()

    private fun TimelineRow.toEntry() = TimelineEntry(
        fileId = fileId,
        captureTime = captureTime,
        kind = MediaKind.valueOf(kind),
        mimeType = mimeType,
        etag = etag,
        width = width,
        height = height,
        favorite = favorite,
        isLivePhoto = livePhotoPeer != null,
        blurHash = blurHash,
    )
}
