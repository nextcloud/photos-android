/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.BackupLedgerEntity
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupSkipReason
import com.nextcloud.photos.core.model.BackupState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What the backup screen (SPEC §7.18.6) and the device photos of the Library (§7.18.7) read from the ledger. */
interface BackupLedgerReader {
    /** How many files on the device are in each state. */
    fun counts(account: AccountId): Flow<Map<BackupState, Int>>

    /** The files on the device that are not on the server yet and not left out by choice, newest first. */
    fun notBackedUp(account: AccountId): Flow<List<BackupLedgerItem>>

    /** The files whose upload failed, with the reason, newest failure first. */
    fun failed(account: AccountId): Flow<List<BackupLedgerItem>>

    /** How many files of each backed-up folder (`RELATIVE_PATH`) are in each state. */
    fun folderCounts(account: AccountId): Flow<Map<String, Map<BackupState, Int>>>

    /** One file as the ledger knows it, null while it has no row. */
    fun item(account: AccountId, mediaStoreId: Long): Flow<BackupLedgerItem?>
}

/** Reads the backup ledger of an account (SPEC §7.18.3), for duplicate protection, the backup screen and tests. */
@Singleton
class BackupLedger @Inject constructor(private val databases: LibraryDatabases, private val media: DeviceMediaSource) :
    BackupLedgerReader {
    override fun counts(account: AccountId): Flow<Map<BackupState, Int>> =
        databases.get(account).backupLedgerDao().observeCounts().map { rows ->
            rows.mapNotNull { row -> enumOrNull<BackupState>(row.state)?.let { it to row.count } }.toMap()
        }

    suspend fun items(account: AccountId): List<BackupLedgerItem> =
        databases.get(account).backupLedgerDao().all().map { it.toModel() }

    override fun notBackedUp(account: AccountId): Flow<List<BackupLedgerItem>> =
        databases.get(account).backupLedgerDao().observeNotBackedUp().map { rows -> rows.map { it.toModel() } }

    override fun failed(account: AccountId): Flow<List<BackupLedgerItem>> =
        databases.get(account).backupLedgerDao().observeFailed().map { rows -> rows.map { it.toModel() } }

    override fun folderCounts(account: AccountId): Flow<Map<String, Map<BackupState, Int>>> =
        databases.get(account).backupLedgerDao().observeFolderCounts().map { rows ->
            rows.groupBy { it.folder }.mapValues { (_, counts) ->
                counts.mapNotNull { row -> enumOrNull<BackupState>(row.state)?.let { it to row.count } }.toMap()
            }
        }

    override fun item(account: AccountId, mediaStoreId: Long): Flow<BackupLedgerItem?> =
        databases.get(account).backupLedgerDao().observeByMediaStoreId(mediaStoreId).map { it?.toModel() }

    /** The failed files among [mediaStoreIds] wait for their upload again, with new attempts. */
    suspend fun retry(account: AccountId, mediaStoreIds: Collection<Long>) {
        databases.get(account).backupLedgerDao().retry(mediaStoreIds.toList(), System.currentTimeMillis())
    }

    /**
     * The SHA-256 of a file (hex), computed the first time it is asked for and kept until the file changes (SPEC
     * §7.18.3 "computed lazily"): duplicate protection and "Free up space" compare it with the server's checksum.
     */
    suspend fun contentHash(account: AccountId, mediaStoreId: Long): String? = withContext(Dispatchers.IO) {
        val dao = databases.get(account).backupLedgerDao()
        val row = dao.byMediaStoreId(mediaStoreId) ?: return@withContext null
        row.contentHash?.let { return@withContext it }
        val hash = runCatching {
            media.open(row.volume, mediaStoreId, row.video)?.use { LocalHashes.digest(it, SHA_256) }
        }.onFailure { PhotosLog.w(TAG, "File not readable for its checksum", it) }.getOrNull()
        // Kept only if the file is still as the ledger knows it; otherwise the next pass refreshes the row first.
        hash?.also { dao.setContentHash(mediaStoreId, it, row.size, row.dateModified) }
    }

    private companion object {
        const val TAG = "BackupLedger"
        const val SHA_256 = "SHA-256"
    }
}

internal inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
    name?.let { value -> enumValues<T>().firstOrNull { it.name == value } }

internal fun BackupLedgerEntity.toModel() = BackupLedgerItem(
    mediaStoreId = mediaStoreId,
    volume = volume,
    relativePath = relativePath,
    displayName = displayName,
    mimeType = mimeType,
    video = video,
    size = size,
    dateTaken = dateTaken,
    dateModified = dateModified,
    dateAdded = dateAdded,
    generationAdded = generationAdded,
    generationModified = generation,
    folder = folder,
    exifDateTime = exifDateTime,
    contentHash = contentHash,
    // An unknown state (written by a newer version) is treated as waiting: it is looked at again, never lost.
    state = enumOrNull<BackupState>(state) ?: BackupState.PENDING,
    skipReason = enumOrNull<BackupSkipReason>(skipReason),
    remotePath = remotePath,
    remoteFileId = remoteFileId,
    remoteEtag = remoteEtag,
    matchedBy = enumOrNull<BackupMatch>(matchedBy),
    attempts = attempts,
    lastError = lastError,
    present = present,
    firstSeen = firstSeen,
    updatedAt = updatedAt,
    chunkUploadId = chunkUploadId,
    chunkSize = chunkSize,
    uploadedBytes = uploadedBytes,
    rowId = id,
)

internal fun BackupLedgerItem.toEntity() = BackupLedgerEntity(
    id = rowId,
    mediaStoreId = mediaStoreId,
    volume = volume,
    relativePath = relativePath,
    displayName = displayName,
    mimeType = mimeType,
    video = video,
    size = size,
    dateTaken = dateTaken,
    dateModified = dateModified,
    dateAdded = dateAdded,
    generationAdded = generationAdded,
    generation = generationModified,
    folder = folder,
    exifDateTime = exifDateTime,
    contentHash = contentHash,
    state = state.name,
    skipReason = skipReason?.name,
    remotePath = remotePath,
    remoteFileId = remoteFileId,
    remoteEtag = remoteEtag,
    matchedBy = matchedBy?.name,
    attempts = attempts,
    lastError = lastError,
    present = present,
    firstSeen = firstSeen,
    updatedAt = updatedAt,
    chunkUploadId = chunkUploadId,
    chunkSize = chunkSize,
    uploadedBytes = uploadedBytes,
)
