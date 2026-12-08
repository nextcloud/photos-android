/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.trash

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.TrashService
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

/** How a restore or a permanent delete of several items went: what worked and the first failure, if any. */
data class TrashResult(val done: List<String>, val failed: List<String>, val failure: Throwable? = null)

/**
 * "Recently deleted" (SPEC §7.14, as iOS §7.14): the photos and videos in the server's trash bin, which the server
 * keeps (requires `files.undelete`). Restore and permanent delete need the server (there is nothing to show offline),
 * so they are not queued; after a restore the library syncs, so the photos are back at once.
 */
@Singleton
class TrashRepository @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val trash: TrashService,
    private val features: ServerFeaturesRepository,
    private val sync: LibrarySync,
) {
    /** The trashed files with a type the library shows (its image and video types), newest deletion first. */
    suspend fun list(account: Account): List<TrashedItem> {
        val config = features.observeCurrent(account)?.photos ?: PhotosConfig()
        val types = (config.imageMimes + config.videoMimes + EXTRA_TYPES).toSet()
        return trash.list(credentials.credentials(account), types)
    }

    /** Restores the items, at most [PARALLEL] at a time (as the web app), then syncs the library. */
    suspend fun restore(account: Account, items: List<TrashedItem>): TrashResult =
        each(account, items) { credentials, item -> trash.restore(credentials, item.trashName) }
            .also { if (it.done.isNotEmpty()) sync.sync(account, SyncReason.SYNC_NOW) }

    suspend fun deletePermanently(account: Account, items: List<TrashedItem>): TrashResult =
        each(account, items) { credentials, item -> trash.deletePermanently(credentials, item.trashName) }

    /** Empties the whole trash bin, also the files this view does not show (the confirmation says so). */
    suspend fun empty(account: Account) {
        trash.empty(credentials.credentials(account))
    }

    private suspend fun each(
        account: Account,
        items: List<TrashedItem>,
        action: suspend (com.nextcloud.photos.core.network.ClientCredentials, TrashedItem) -> Unit,
    ): TrashResult {
        val credentials = credentials.credentials(account)
        val permits = Semaphore(PARALLEL)
        val results = coroutineScope {
            items.map { item ->
                async {
                    permits.withPermit { item.trashName to runCatching { action(credentials, item) }.exceptionOrNull() }
                }
            }.awaitAll()
        }
        val failures = results.filter { it.second != null }
        failures.firstOrNull()?.second?.let { PhotosLog.w(TAG, "${failures.size} trash bin actions failed", it) }
        return TrashResult(
            done = results.filter { it.second == null }.map { it.first },
            failed = failures.map { it.first },
            failure = failures.firstOrNull()?.second,
        )
    }

    private companion object {
        const val TAG = "TrashRepository"
        const val PARALLEL = 5

        /** Types the library can show that a server's Photos settings may not list (as iOS `MimeTypes.appleExtras`). */
        val EXTRA_TYPES = listOf("image/heic", "image/heif", "image/tiff", "image/x-dcraw")
    }
}
