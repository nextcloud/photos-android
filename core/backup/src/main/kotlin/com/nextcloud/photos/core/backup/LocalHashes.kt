/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.domain.backup.ChecksumAlgorithm
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hashes of device files for comparing with a server checksum (SPEC §7.18.4 layer 4): SHA-256 through the ledger,
 * which keeps it ([BackupLedger.contentHash]), SHA-1 and MD5 (what other clients send) read when asked.
 */
@Singleton
class LocalHashes @Inject constructor(private val ledger: BackupLedger, private val media: DeviceMediaSource) {
    /** The hex hash of [item]'s file, null when it cannot be read. */
    suspend fun hash(account: AccountId, item: BackupLedgerItem, algorithm: ChecksumAlgorithm): String? {
        val id = item.mediaStoreId ?: return null
        if (algorithm == ChecksumAlgorithm.SHA256) return item.contentHash ?: ledger.contentHash(account, id)
        return withContext(Dispatchers.IO) {
            runCatching { media.open(item.volume, id, item.video)?.use { digest(it, algorithm.javaName) } }
                .onFailure { PhotosLog.w(TAG, "File not readable for its checksum", it) }
                .getOrNull()
        }
    }

    companion object {
        private const val TAG = "LocalHashes"
        private const val BUFFER_SIZE = 64 * 1024

        /** The hex digest of [input] with the `MessageDigest` algorithm [name]. */
        fun digest(input: InputStream, name: String): String {
            val digest = MessageDigest.getInstance(name)
            val buffer = ByteArray(BUFFER_SIZE)
            var read = input.read(buffer)
            while (read >= 0) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
