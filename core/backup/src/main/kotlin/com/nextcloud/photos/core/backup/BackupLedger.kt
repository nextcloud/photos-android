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
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the backup ledger of an account (SPEC §7.18.3), for duplicate protection, the backup screen and tests. */
@Singleton
class BackupLedger @Inject constructor(private val databases: LibraryDatabases, private val media: DeviceMediaSource) {
    /** How many files on the device are in each state. */
    fun counts(account: AccountId): Flow<Map<BackupState, Int>> =
        databases.get(account).backupLedgerDao().observeCounts().map { rows ->
            rows.mapNotNull { row -> enumOrNull<BackupState>(row.state)?.let { it to row.count } }.toMap()
        }

    suspend fun items(account: AccountId): List<BackupLedgerItem> =
        databases.get(account).backupLedgerDao().all().map { it.toModel() }

    /**
     * The SHA-256 of a file (hex), computed the first time it is asked for and kept until the file changes (SPEC
     * §7.18.3 "computed lazily"): duplicate protection and "Free up space" compare it with the server's checksum.
     */
    suspend fun contentHash(account: AccountId, mediaStoreId: Long): String? = withContext(Dispatchers.IO) {
        val dao = databases.get(account).backupLedgerDao()
        val row = dao.byMediaStoreId(mediaStoreId) ?: return@withContext null
        row.contentHash?.let { return@withContext it }
        val hash = runCatching {
            media.open(row.volume, mediaStoreId, row.video)?.use { input ->
                val digest = MessageDigest.getInstance(SHA_256)
                val buffer = ByteArray(BUFFER_SIZE)
                var read = input.read(buffer)
                while (read >= 0) {
                    digest.update(buffer, 0, read)
                    read = input.read(buffer)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        }.onFailure { PhotosLog.w(TAG, "File not readable for its checksum", it) }.getOrNull()
        // Kept only if the file is still as the ledger knows it; otherwise the next pass refreshes the row first.
        hash?.also { dao.setContentHash(mediaStoreId, it, row.size, row.dateModified) }
    }

    private companion object {
        const val TAG = "BackupLedger"
        const val SHA_256 = "SHA-256"
        const val BUFFER_SIZE = 64 * 1024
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
)
