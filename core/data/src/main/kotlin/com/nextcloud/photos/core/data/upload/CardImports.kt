/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.cardimport.CardGroup
import com.nextcloud.photos.core.domain.cardimport.CardImportLedger
import com.nextcloud.photos.core.domain.cardimport.CardItem
import com.nextcloud.photos.core.domain.cardimport.CardMatching
import com.nextcloud.photos.core.domain.cardimport.DestinationPattern
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.backup.BackupLookupService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Import from a camera, memory card or drive (SPEC §7.18.9, as iOS §15.2 `CardImporter`): which files are on the
 * server already ("New items only"), and the chosen shots into the upload queue, each into its date folder.
 */
@Singleton
class CardImports @Inject constructor(
    private val queue: UploadQueue,
    private val lookup: BackupLookupService,
    private val credentials: AccountCredentialsProvider,
    private val storage: AccountStorage,
) {
    private val lock = Mutex()

    /**
     * The ids of [items] that are on [account]'s server already: imported or found before (the ledger), or matched
     * by one time search per day of shots. Offline, or when the search fails, only the ledger answers.
     */
    suspend fun onServer(account: Account, items: List<CardItem>): Set<String> {
        val ledger = ledger(account.id)
        val found = items.filter { it in ledger }.map { it.id }.toMutableSet()
        val rest = items.filter { it.id !in found && it.capturedAt != null }
        val matched = mutableListOf<CardItem>()
        try {
            val client = credentials.credentials(account)
            for (window in CardMatching.windows(rest)) {
                val times = window.mapNotNull { it.capturedAt }
                val candidates = lookup.byTime(
                    client,
                    times.min() - CardMatching.MARGIN,
                    times.max() + CardMatching.MARGIN,
                )
                window.filter { CardMatching.isOnServer(it, candidates) }.forEach { matched += it }
            }
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Looking for the card's files on the server failed", e)
        }
        if (matched.isNotEmpty()) save(account.id, ledger(account.id).recorded(matched))
        return found + matched.map { it.id }
    }

    /**
     * Queues every file of [groups] for [account], into [pattern]'s folder for the group's capture time (a RAW + JPEG
     * pair into one folder). Returns how many files were queued.
     */
    suspend fun import(
        account: AccountId,
        groups: List<CardGroup>,
        pattern: DestinationPattern,
        camera: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        val files = groups.flatMap { group ->
            val folder = pattern.folder(group.capturedAt, camera, zone)
            group.items.map { ImportFile(it.id, folder, it.capturedAt) }
        }
        return queue.enqueueImport(account, files)
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), LEDGER)

    private suspend fun ledger(account: AccountId): CardImportLedger = lock.withLock {
        withContext(Dispatchers.IO) {
            file(account).takeIf { it.exists() }?.readText()?.let(CardImportLedger::decode) ?: CardImportLedger()
        }
    }

    private suspend fun save(account: AccountId, ledger: CardImportLedger) = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val target = file(account)
                target.parentFile?.mkdirs()
                val temporary = File(target.parentFile, "$LEDGER.tmp")
                temporary.writeText(ledger.encode())
                temporary.renameTo(target)
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Keeping the card import ledger failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "CardImports"
        const val LEDGER = "card-import.json"
    }
}
