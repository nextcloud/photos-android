/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingArchive
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.PhotosConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Archive and unarchive (SPEC §7.13, as iOS §7.13): the web app's `/.archive/<path>` convention, through the outbox, so
 * it works offline and the photos leave the library (or come back) at once. Only the user's own files that they may
 * delete are moved ([ArchivePaths.canMove]).
 */
@Singleton
class ArchiveRepository @Inject constructor(
    private val outbox: Outbox,
    private val features: ServerFeaturesRepository,
) {
    suspend fun archive(account: Account, fileIds: List<Long>, archive: Boolean): PendingArchive =
        outbox.archive(account.id, fileIds, archive, timelineFolders(account)) { row ->
            ArchivePaths.canMove(row.toMediaItem(), account.userId)
        }

    /** Takes back what [archive] did; returns how many files go back. */
    suspend fun undo(account: Account, pending: PendingArchive): Int = outbox.undo(pending, timelineFolders(account))

    private suspend fun timelineFolders(account: Account): List<String> =
        (features.observeCurrent(account)?.photos ?: PhotosConfig()).sourceFolders
}
