/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.domain.backup.ChecksumAlgorithm
import com.nextcloud.photos.core.domain.backup.DeviceCleanup
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.FreeUpCandidate
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.FreeUpPlan
import com.nextcloud.photos.core.model.FreeUpProgress
import com.nextcloud.photos.core.model.FreeUpTally
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.backup.BackupLookupService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The quick estimate of "Free up space" for the backup screen (SPEC §7.18.8), without the server. */
fun interface FreeUpEstimator {
    suspend fun estimate(account: AccountId, options: FreeUpOptions): FreeUpEstimate
}

/** "Free up space" (SPEC §7.18.8) for the screens: [DeviceFreeUp]. */
interface FreeUpService : FreeUpEstimator {
    /** The files that may go, checked with the server's listing now, newest first, and those that stay by reason. */
    suspend fun plan(account: Account, options: FreeUpOptions, progress: (FreeUpProgress) -> Unit = {}): FreeUpPlan

    /** The last check of [mediaStoreIds] right before the removal, with checksums; only its candidates may go. */
    suspend fun recheck(
        account: Account,
        mediaStoreIds: Collection<Long>,
        options: FreeUpOptions,
        progress: (FreeUpProgress) -> Unit = {},
    ): FreeUpPlan

    /** After the system's removal: what left the device leaves it in the ledger too. */
    suspend fun removed(account: AccountId, candidates: Collection<BackupLedgerItem>): FreeUpRemoval
}

/** What a removal did: the files that left the device, and their size. */
data class FreeUpRemoval(val count: Int, val bytes: Long, val mediaStoreIds: Set<Long>)

/**
 * Free up space on this device (SPEC §7.18.8, as iOS §22.1): which of the device's backed-up photos and videos may go,
 * checked with the server ([DeviceCleanup] has the rules), and the ledger after a removal. It only reads from the
 * server; nothing is ever deleted there. The removal itself is the system's (`MediaStore.createTrashRequest`, see
 * [DeviceMediaRemover]).
 */
@Singleton
class DeviceFreeUp @Inject constructor(
    private val databases: LibraryDatabases,
    private val media: DeviceMediaSource,
    private val lookup: BackupLookupService,
    private val credentials: AccountCredentialsProvider,
    private val clock: BackupClock,
) : FreeUpService {
    /** The quick estimate for the backup screen: the keep rules over the ledger and MediaStore, no server. */
    override suspend fun estimate(account: AccountId, options: FreeUpOptions): FreeUpEstimate =
        withContext(Dispatchers.IO) {
            val (open, _) = sort(rows(account), options) ?: return@withContext FreeUpEstimate()
            FreeUpEstimate(open.size, open.sumOf { it.second.size })
        }

    /**
     * The files that may go, checked with the server's listing now (sizes and file ids), newest first, and those that
     * stay by reason.
     *
     * @throws com.nextcloud.photos.core.network.NetworkException when the server could not be asked
     */
    override suspend fun plan(
        account: Account,
        options: FreeUpOptions,
        progress: (FreeUpProgress) -> Unit,
    ): FreeUpPlan = withContext(Dispatchers.IO) { check(account, rows(account.id), options, hash = false, progress) }

    /**
     * Checks [mediaStoreIds] once more right before they are removed: the ledger, MediaStore (a photo may have become
     * a favourite or changed meanwhile), the server's listing and, where the server keeps one, the checksum of the
     * device's bytes. Only what this returns as candidates may be removed.
     */
    override suspend fun recheck(
        account: Account,
        mediaStoreIds: Collection<Long>,
        options: FreeUpOptions,
        progress: (FreeUpProgress) -> Unit,
    ): FreeUpPlan = withContext(Dispatchers.IO) {
        val wanted = mediaStoreIds.toSet()
        check(account, rows(account.id).filter { it.mediaStoreId in wanted }, options, hash = true, progress)
    }

    /**
     * After the system removed (or did not remove) [candidates]: the files MediaStore no longer shows (deleted or in
     * the trash) leave the device in the ledger. Their rows stay as uploaded or matched, not on the device, so
     * duplicate protection still knows them and a file restored from the trash is found on the server again.
     */
    override suspend fun removed(account: AccountId, candidates: Collection<BackupLedgerItem>): FreeUpRemoval =
        withContext(Dispatchers.IO) {
            val gone = gone(candidates) ?: return@withContext FreeUpRemoval(0, 0, emptySet())
            val dao = databases.get(account).backupLedgerDao()
            val now = clock.now()
            val ids = gone.mapNotNull { it.mediaStoreId }
            val stored = if (ids.isEmpty()) emptyList() else dao.byMediaStoreIds(ids).map { it.toModel() }
            val upserts = stored.filter { it.state.isOnServer }.map { it.copy(present = false, updatedAt = now) }
            val deletes = stored.filterNot { it.state.isOnServer }.map { it.rowId }
            dao.apply(upserts.map { it.toEntity() }, deletes)
            FreeUpRemoval(gone.size, gone.sumOf { it.size }, ids.toSet())
        }

    /** The rows of [candidates] whose files MediaStore no longer shows; null when MediaStore could not be read. */
    private fun gone(candidates: Collection<BackupLedgerItem>): List<BackupLedgerItem>? {
        val result = ArrayList<BackupLedgerItem>()
        for ((volume, items) in candidates.filter { it.mediaStoreId != null }.groupBy { it.volume }) {
            val present = media.read(volume, items.mapNotNull { it.mediaStoreId })?.map { it.id }?.toSet()
                ?: return null
            items.filterTo(result) { it.mediaStoreId !in present }
        }
        return result
    }

    private suspend fun rows(account: AccountId): List<BackupLedgerItem> =
        databases.get(account).backupLedgerDao().onServerOnDevice().map { it.toModel() }

    /**
     * The rows split by the keep rules with what MediaStore says now: the open ones with their device file, and those
     * that stay. Rows whose file MediaStore no longer has are left out (they are not on the device); null when
     * MediaStore could not be read.
     */
    private fun sort(
        rows: List<BackupLedgerItem>,
        options: FreeUpOptions,
    ): Pair<List<Pair<BackupLedgerItem, DeviceMedia>>, MutableMap<FreeUpKeepReason, FreeUpTally>>? {
        val now = clock.now()
        val device = HashMap<Pair<String, Long>, DeviceMedia>()
        for ((volume, items) in rows.groupBy { it.volume }) {
            val read = media.read(volume, items.mapNotNull { it.mediaStoreId }) ?: return null
            read.forEach { device[volume to it.id] = it }
        }
        val open = ArrayList<Pair<BackupLedgerItem, DeviceMedia>>()
        val kept = HashMap<FreeUpKeepReason, FreeUpTally>()
        val onDevice = rows.mapNotNull { item ->
            item.mediaStoreId?.let { device[item.volume to it] }?.let { item to it }
        }
        for ((item, file) in onDevice) {
            val reason = DeviceCleanup.keepReason(item, file, options, now)
            if (reason == null) open += item to file else kept.add(reason, file.size)
        }
        return open to kept
    }

    @Suppress("LongParameterList")
    private suspend fun check(
        account: Account,
        rows: List<BackupLedgerItem>,
        options: FreeUpOptions,
        hash: Boolean,
        progress: (FreeUpProgress) -> Unit,
    ): FreeUpPlan {
        // MediaStore not readable: nothing is offered.
        val (open, kept) = sort(rows, options) ?: return FreeUpPlan()
        val folders = DeviceCleanup.folders(open.map { it.first }).toList()
        val listing = HashMap<String, ServerMediaFile>()
        if (folders.isNotEmpty()) {
            val client = credentials.credentials(account)
            folders.forEachIndexed { index, folder ->
                currentCoroutineContext().ensureActive()
                lookup.folder(client, folder).orEmpty().forEach { listing[DeviceCleanup.normalized(it.path)] = it }
                progress(FreeUpProgress.Listing(index + 1, folders.size))
            }
        }
        val verified = open.filter { (item, file) ->
            DeviceCleanup.isVerified(item, file, listing).also {
                if (!it) kept.add(FreeUpKeepReason.NOT_VERIFIED, file.size)
            }
        }
        val matching = if (hash) {
            verified.filterIndexed { index, (item, file) ->
                currentCoroutineContext().ensureActive()
                checksumMatches(item, listing).also {
                    if (!it) kept.add(FreeUpKeepReason.NOT_VERIFIED, file.size)
                    progress(FreeUpProgress.Hashing(index + 1, verified.size))
                }
            }
        } else {
            verified
        }
        val candidates = matching.map { (item, file) -> FreeUpCandidate(item, file.size, file.dateTaken) }
            .sortedWith(compareByDescending<FreeUpCandidate> { it.takenAt ?: Long.MIN_VALUE }.thenBy { it.item.rowId })
        return FreeUpPlan(candidates, kept)
    }

    /** Where the server keeps a checksum of the file, the device's bytes (read now) have the same. */
    private fun checksumMatches(item: BackupLedgerItem, listing: Map<String, ServerMediaFile>): Boolean {
        val file = DeviceCleanup.serverFile(item, listing) ?: return false
        val expected = DeviceCleanup.expectedChecksum(file) ?: return true
        return DeviceCleanup.checksumMatches(expected, digest(item, expected.algorithm))
    }

    private fun digest(item: BackupLedgerItem, algorithm: ChecksumAlgorithm): String? = runCatching {
        media.open(item.volume, requireNotNull(item.mediaStoreId), item.video)?.use {
            LocalHashes.digest(it, algorithm.javaName)
        }
    }.onFailure { PhotosLog.w(TAG, "File not readable for its checksum", it) }.getOrNull()

    private fun MutableMap<FreeUpKeepReason, FreeUpTally>.add(reason: FreeUpKeepReason, bytes: Long) {
        this[reason] = (this[reason] ?: FreeUpTally()) + bytes
    }

    private companion object {
        const val TAG = "DeviceFreeUp"
    }
}
