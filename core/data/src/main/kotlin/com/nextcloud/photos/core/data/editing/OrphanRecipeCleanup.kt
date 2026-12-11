/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.FileIdLookupService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The orphaned edit recipes after a sync (as iOS `OrphanRecipeCleanup`, iOS SPEC §22.5.3): started at the end of a
 * sync that walked the whole library (every timeline folder read in full or reconciled), never after one that only
 * looked at changes; in the background, so the sync is not held up. The rules are [EditLibrary.removeOrphans]'s.
 */
@Singleton
class OrphanRecipeCleanup(
    private val databases: LibraryDatabases,
    private val edits: EditLibrary,
    private val lookup: FileIdLookupService,
    private val scope: CoroutineScope,
) {
    @Inject
    constructor(databases: LibraryDatabases, edits: EditLibrary, lookup: FileIdLookupService) :
        this(databases, edits, lookup, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    /** Starts a look for [account] in the background (at most one a day; [EditLibrary.removeOrphans] decides). */
    fun afterFullSync(account: Account) {
        scope.launch { run(account) }
    }

    /** One look: the index's newest own file is the canary; the index and the albums tell which photos are known. */
    suspend fun run(account: Account): OrphanReport {
        val db = databases.get(account.id)
        val canary = db.mediaDao().newestOwnFileId() ?: return OrphanReport()
        return edits.removeOrphans(account, lookup, canary) { ids ->
            ids.chunked(QUERY_CHUNK).flatMap { chunk ->
                db.mediaDao().indexedFileIds(chunk) + db.albumItemDao().albumFileIds(chunk)
            }.toSet()
        }
    }

    private companion object {
        /** SQLite's limit of bound values per query is 999. */
        const val QUERY_CHUNK = 500
    }
}
