/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.domain.companion.WatchCandidate
import com.nextcloud.photos.core.domain.companion.WatchDigestPlan
import com.nextcloud.photos.core.domain.widgets.WidgetPhotos
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** The photos the watch's digest is made of (SPEC §10), read from the account's library database only. */
interface WatchLibrary {
    /** Today's On this day memories (ME-1), nearest year first. */
    suspend fun onThisDay(account: Account): List<Memory>

    /** The newest memory for a day without On this day: the year in review, else the newest trip. */
    suspend fun newestMemory(account: Account): Memory?

    /** Still images of [ids] that are not archived, with what the watch shows of them. */
    suspend fun photos(account: Account, ids: List<Long>): List<WatchCandidate>

    /** Favourite still images, newest first, enough for the digest. */
    suspend fun favorites(account: Account): List<WatchCandidate>

    /** Something the digest is made of changed (memories, favourites). */
    fun changes(account: Account): Flow<Unit>
}

class RepositoryWatchLibrary @Inject constructor(
    private val library: LibraryRepository,
    private val memories: MemoriesRepository,
) : WatchLibrary {
    override suspend fun onThisDay(account: Account): List<Memory> = memories.memories(account.id).first().onThisDay

    override suspend fun newestMemory(account: Account): Memory? {
        val snapshot = memories.memories(account.id).first()
        return snapshot.recap ?: snapshot.trips.firstOrNull()
    }

    override suspend fun photos(account: Account, ids: List<Long>): List<WatchCandidate> =
        library.items(account.id, ids.take(WidgetPhotos.LIMIT)).filter(::isEligible).map { it.candidate() }

    override suspend fun favorites(account: Account): List<WatchCandidate> {
        // Twice the limit: some of them may be today's and are left out of the favourites.
        val entries = WidgetPhotos.eligible(library.timeline(account.id, TimelineFilter.FAVORITES).first())
            .take(WatchDigestPlan.FAVORITES_LIMIT * 2)
        val places = library.items(account.id, entries.map { it.fileId }).associate { it.fileId to it.place }
        return entries.map {
            WatchCandidate(it.fileId, it.etag, it.captureTime, it.captureOffset, places[it.fileId].nonBlank(), true)
        }
    }

    override fun changes(account: Account): Flow<Unit> = combine(
        memories.memories(account.id),
        library.timeline(account.id, TimelineFilter.FAVORITES),
    ) { _, _ -> }

    private fun isEligible(item: MediaItem) =
        item.kind == MediaKind.IMAGE && !item.isLivePhotoVideo && !ArchivePaths.isArchived(item.path)

    private fun MediaItem.candidate() = WatchCandidate(fileId, etag, captureTime, null, place.nonBlank(), favorite)

    private fun String?.nonBlank() = this?.takeIf { it.isNotBlank() }
}
