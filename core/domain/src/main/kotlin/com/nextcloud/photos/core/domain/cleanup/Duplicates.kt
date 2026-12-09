/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import com.nextcloud.photos.core.model.MediaItem

/**
 * Exact duplicates by size + capture second + pixel size (SPEC §7.15, as iOS `Duplicates` and the web app's
 * `duplicates.ts`): identical copies of one file in different folders. No perceptual comparison here; similar shots
 * are their own section.
 */
object Duplicates {
    /** Copies of one file, sorted by path; [wastedBytes] is what all but one of them take. */
    data class Group(val id: String, val items: List<MediaItem>) {
        val wastedBytes: Long get() = items.drop(1).sumOf { it.size }
    }

    /** Why a copy is the one suggested to keep. */
    enum class KeepReason {
        /** The only copy marked as favourite. */
        FAVORITE,

        /** The other copies are shared with the user or cannot be deleted by them; this is the user's own file. */
        OWN_FILE,

        /** The copy that has been on the server the longest. */
        OLDEST,

        /** No difference found: the first by path. */
        FIRST_BY_PATH,
    }

    data class Keeper(val fileId: Long, val reason: KeepReason)

    /** Groups of two or more copies, those wasting the most bytes first. Items without a pixel size are skipped. */
    fun groups(items: List<MediaItem>): List<Group> = items.asSequence()
        .filter { it.size > 0 && it.width != null && it.height != null && !it.isLivePhotoVideo }
        .groupBy { "${it.size}-${it.captureTime}-${it.width}x${it.height}" }
        .filter { it.value.size >= 2 }
        .map { (key, members) -> Group(key, members.sortedBy { it.path }) }
        .sortedWith(compareByDescending<Group> { it.wastedBytes }.thenBy { it.id })

    /**
     * The copy suggested to keep (SPEC §7.15 "keep the best", as iOS): the favourite, else the user's own file, else
     * the copy that has been on the server the longest, else the first by path. The user can pick another one.
     */
    @Suppress("ReturnCount") // one return per rule, in the order of the rules
    fun keeper(copies: List<MediaItem>): Keeper? {
        val first = copies.minByOrNull { it.path } ?: return null
        val favorites = copies.filter { it.favorite }
        if (favorites.size == 1 && copies.size > 1) return Keeper(favorites[0].fileId, KeepReason.FAVORITE)
        val pool = favorites.ifEmpty { copies }
        val own = pool.filter { it.mountType.isNullOrEmpty() && Cleanup.canDelete(it) }
        if (own.size == 1 && pool.size > 1) return Keeper(own[0].fileId, KeepReason.OWN_FILE)
        val candidates = own.ifEmpty { pool }.sortedBy { it.path }
        val dates = candidates.map { it.uploadTime ?: it.modifiedTime }
        val oldest = dates.min()
        if (dates.count { it == oldest } == 1) {
            return Keeper(candidates[dates.indexOf(oldest)].fileId, KeepReason.OLDEST)
        }
        return Keeper(candidates.firstOrNull()?.fileId ?: first.fileId, KeepReason.FIRST_BY_PATH)
    }

    /** The copies a delete of [group] removes when [keptId] is kept: all others the user may delete. */
    fun deletable(group: Group, keptId: Long): List<MediaItem> =
        group.items.filter { it.fileId != keptId && Cleanup.canDelete(it) }
}

/**
 * The headline of Clean up (as iOS `CleanUpTotals`): the bytes the sections could free, each file counted once (a large
 * video can also be a duplicate copy).
 */
object CleanupTotals {
    fun bytes(sections: List<List<MediaItem>>): Long =
        sections.asSequence().flatten().distinctBy { it.fileId }.sumOf { it.size }
}
