/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toMediaItem
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.domain.cleanup.SimilarShots
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** An own album the deleted duplicates leave (SPEC §7.15); the kept copy can be added to it instead. */
data class LosingAlbum(val id: Long, val name: String)

/** A set of identical copies with the copy suggested to keep (SPEC §7.15). */
data class DuplicateSet(val group: Duplicates.Group, val suggested: Duplicates.Keeper) {
    val id: String get() = group.id
}

/** Photos that can be compared for similar shots, and those this device compared in their current version. */
data class SimilarCounts(val total: Int, val compared: Int) {
    val complete: Boolean get() = compared >= total
}

/** A series of similar shots with the files of its shots, for review (SPEC §7.15). */
data class SimilarShotSet(val group: SimilarShots.Group, val items: Map<Long, MediaItem>) {
    val id: Long get() = group.id

    /** The shots, each as the files that make it up (the shown file first), as far as they are in the index. */
    val shots: List<List<MediaItem>> get() = group.shots.map { shot ->
        shot.mapNotNull { items[it] }
    }.filter { it.isNotEmpty() }
}

/**
 * Clean up (SPEC §7.15, as iOS §19.3) from the library index: store queries narrow the library down to the possible
 * candidates, the rules in core/domain ([Cleanup], [Duplicates]) decide. Updates when the index changes (a delete takes
 * the deleted copies out at once). Archived items and hidden Live Photo videos are never offered.
 */
@Singleton
class CleanupRepository @Inject constructor(private val databases: LibraryDatabases) {

    /** Sets of identical copies, those wasting the most first. */
    fun duplicates(account: AccountId): Flow<List<DuplicateSet>> =
        databases.get(account).mediaDao().observeDuplicateCandidates()
            .map { rows ->
                Duplicates.groups(rows.map { it.toMediaItem() }).mapNotNull { group ->
                    Duplicates.keeper(group.items)?.let { DuplicateSet(group, it) }
                }
            }
            .flowOn(Dispatchers.Default)

    /** Screenshots, screen recordings and large videos, each largest first; empty categories are left out. */
    fun candidates(account: AccountId): Flow<List<Cleanup.Candidates>> =
        databases.get(account).mediaDao().observeCleanupCandidates()
            .map { rows -> Cleanup.candidates(rows.map { it.toMediaItem() }) }
            .flowOn(Dispatchers.Default)

    /**
     * Series of similar shots (SPEC §7.15, as iOS `SimilarityStore.similarShots`) from the hashes this device worked
     * out ([SimilarIndexer]), newest first, each with its best shot; again whenever the index or the hashes change.
     */
    fun similarShots(account: AccountId): Flow<List<SimilarShotSet>> {
        val db = databases.get(account)
        return db.similarityDao().observeHashed()
            .conflate()
            .map { rows ->
                val groups = SimilarShots.groups(rows.map { it.toPhoto() })
                val items = groups.flatMap { it.ids }.chunked(QUERY_CHUNK)
                    .flatMap { db.mediaDao().getAll(it) }
                    .associate { it.fileId to it.toMediaItem() }
                groups.map { group ->
                    SimilarShotSet(group, group.ids.mapNotNull { id -> items[id]?.let { id to it } }.toMap())
                }
            }
            .flowOn(Dispatchers.Default)
    }

    /** How far this device compared the photos for similar shots. */
    fun similarCounts(account: AccountId): Flow<SimilarCounts> = databases.get(account).similarityDao().observeCounts()
        .map { SimilarCounts(total = it.total, compared = it.compared) }
        .distinctUntilChanged()

    /**
     * The user's own albums (as far as the device knows their content) that hold one of [deleting] but not [keptId]:
     * after the delete the photo is gone from them (as iOS `DuplicateAlbumNote`). Sorted by name.
     */
    suspend fun albumsLosing(account: AccountId, deleting: List<Long>, keptId: Long): List<LosingAlbum> {
        val db = databases.get(account)
        // Photos a smart filter put into an album come back by themselves; only those added by hand are lost.
        val items = db.albumItemDao().itemsOfFiles(deleting + keptId).filter { it.origin != FILTERS_ORIGIN }
        val keptIn = items.filter { it.fileId == keptId }.map { it.albumId }.toSet()
        val losing = items.filter { it.fileId != keptId && it.albumId !in keptIn }.map { it.albumId }.toSet()
        return losing.mapNotNull { db.albumDao().get(it) }
            .filter { it.owner == null && !it.deleted }
            .map { LosingAlbum(it.id, it.name) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    private companion object {
        const val FILTERS_ORIGIN = "filters"

        /** File ids per query, below SQLite's limit of variables. */
        const val QUERY_CHUNK = 500
    }
}
