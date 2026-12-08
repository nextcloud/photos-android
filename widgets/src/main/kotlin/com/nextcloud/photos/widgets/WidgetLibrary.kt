/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.domain.widgets.WidgetPhotos
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.model.WidgetSource
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** A photo a widget may show: its id, ETag and capture time (with the offset where the camera wrote one, TL-2). */
data class WidgetCandidate(val fileId: Long, val etag: String, val captureTime: Long, val offset: Int? = null)

/**
 * The photos widgets choose from, read from the account's library database only (SPEC §7.22): still images, nothing
 * archived, at most [WidgetPhotos.LIMIT], in the source's order.
 */
interface WidgetLibrary {
    suspend fun photos(account: Account, source: WidgetSource): List<WidgetCandidate>

    /** Today's On this day (ME-1), nearest year first, each photo with its memory. */
    suspend fun onThisDay(account: Account): List<Pair<WidgetCandidate, Memory>>

    /** Where the photo was taken, when the server knows. */
    suspend fun place(account: Account, fileId: Long): String?
}

class RepositoryWidgetLibrary @Inject constructor(
    private val library: LibraryRepository,
    private val memories: MemoriesRepository,
) : WidgetLibrary {
    override suspend fun photos(account: Account, source: WidgetSource): List<WidgetCandidate> = when (source) {
        WidgetSource.Favorites -> timeline(library.timeline(account.id, TimelineFilter.FAVORITES).first())
        WidgetSource.Library -> timeline(library.timeline(account.id, TimelineFilter.PHOTOS).first())
        WidgetSource.Memories -> items(account, WidgetPhotos.memoryPhotos(memories.memories(account.id).first()))
        is WidgetSource.Album -> timeline(library.albumTimeline(account.id, source.id).first())
        is WidgetSource.Person -> timeline(library.personTimeline(account.id, source.id).first())
    }

    override suspend fun onThisDay(account: Account): List<Pair<WidgetCandidate, Memory>> {
        val today = memories.memories(account.id).first().onThisDay
        val memoryOf = today.flatMap { memory -> memory.items.map { it to memory } }.toMap()
        return items(account, today.flatMap { it.items }).map { it to memoryOf.getValue(it.fileId) }
    }

    override suspend fun place(account: Account, fileId: Long): String? =
        library.items(account.id, listOf(fileId)).firstOrNull()?.place?.takeIf { it.isNotBlank() }

    private fun timeline(entries: List<TimelineEntry>): List<WidgetCandidate> =
        WidgetPhotos.eligible(entries).map { WidgetCandidate(it.fileId, it.etag, it.captureTime, it.captureOffset) }

    /** Photos by id in that order: still images that are not archived. */
    private suspend fun items(account: Account, ids: List<Long>): List<WidgetCandidate> =
        library.items(account.id, ids.take(WidgetPhotos.LIMIT))
            .filter { it.kind == MediaKind.IMAGE && !it.isLivePhotoVideo && !ArchivePaths.isArchived(it.path) }
            .map { WidgetCandidate(it.fileId, it.etag, it.captureTime) }
}
