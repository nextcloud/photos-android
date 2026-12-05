/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.offline

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.OfflineQuality

/** A file the user made available offline, as the library index knows it now (SPEC §7.19). */
data class OfflineWanted(val fileId: Long, val etag: String, val kind: MediaKind, val hasPreview: Boolean = true)

/** A copy on the device: which version of the file it is and in which quality. */
data class OfflineStored(val fileId: Long, val etag: String, val quality: OfflineQuality, val bytes: Long)

/** One file to download (again). */
data class OfflineDownload(val fileId: Long, val quality: OfflineQuality)

/** What one pass does: download what is missing, outdated or in the other quality, and remove what is not wanted. */
data class OfflinePlan(val downloads: List<OfflineDownload>, val removals: List<Long>) {
    val isEmpty: Boolean get() = downloads.isEmpty() && removals.isEmpty()
}

/**
 * Works out an offline pass (SPEC §7.19, as iOS `OfflineManager.syncPins`): pure, so the rules are unit-tested.
 * - A wanted file without a copy, with a copy of another version (its ETag changed on the server) or of the other
 *   quality (the setting changed) is downloaded; the old copy is replaced only once the new one is there.
 * - Videos, and photos the server has no preview of, are kept as originals whatever the setting says: a still would
 *   not play, and there is no preview to keep.
 * - Copies of files that are not wanted any more are removed.
 * Downloads keep the order of [wanted] (the caller lists the newest first).
 */
object OfflinePlanner {
    fun plan(wanted: List<OfflineWanted>, stored: List<OfflineStored>, quality: OfflineQuality): OfflinePlan {
        val copies = stored.associateBy { it.fileId }
        val downloads = wanted.distinctBy { it.fileId }.mapNotNull { file ->
            val target = qualityFor(file, quality)
            val copy = copies[file.fileId]
            val current = copy != null && copy.etag == file.etag && copy.quality == target
            if (current) null else OfflineDownload(file.fileId, target)
        }
        val wantedIds = wanted.mapTo(HashSet()) { it.fileId }
        val removals = stored.map { it.fileId }.filterNot { it in wantedIds }
        return OfflinePlan(downloads, removals)
    }

    /** The quality a file is kept in. */
    fun qualityFor(file: OfflineWanted, setting: OfflineQuality): OfflineQuality =
        if (file.kind == MediaKind.VIDEO || !file.hasPreview) OfflineQuality.ORIGINALS else setting
}
