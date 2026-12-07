/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.ServerMediaFile

/**
 * Layer 5 of duplicate protection (SPEC §7.18.4), right before an upload: what is at the destination now. The upload
 * itself then sends `If-None-Match: *`, so a file that appears after this look is never overwritten; on 412 the
 * destination is looked at again.
 */
sealed interface UploadDestination {
    /** The file is there already (the same name and size, or a Files " (n)" copy of it): no upload. */
    data class Exists(val file: ServerMediaFile) : UploadDestination

    /** Upload to [path]: the planned path, or the first free " (n)" name as the Files app picks it. */
    data class Free(val path: String) : UploadDestination

    /** Every name up to " (100)" is taken by other files; the Files app gives up there too. */
    data object NoFreeName : UploadDestination

    companion object {
        /** @param files the files of [path]'s folder now (empty when the folder does not exist) */
        fun of(item: BackupLedgerItem, path: String, files: List<ServerMediaFile>): UploadDestination {
            BackupMatcher.inFolder(item, path, files)?.let { return Exists(it) }
            val folder = path.substringBeforeLast('/')
            val taken = files.mapTo(HashSet()) { "$folder/${it.name}" }
            return FilesNameCollision.availablePath(path) { it in taken }?.let(::Free) ?: NoFreeName
        }
    }
}
