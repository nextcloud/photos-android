/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.backup

import com.nextcloud.android.lib.resources.photos.ReadMediaFolderRemoteOperation
import com.nextcloud.android.lib.resources.photos.SearchMediaByTimeRemoteOperation
import com.nextcloud.android.lib.resources.photos.model.MediaTimeSearchQuery
import com.nextcloud.android.lib.resources.photos.model.PhotoEntry
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.owncloud.android.lib.common.operations.RemoteOperationResult.ResultCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What backup asks the server before it uploads a device photo (SPEC §7.18.4); read only. */
interface BackupLookupService {
    /** The files directly in [folder] (below the user's files root), null when the folder does not exist. */
    suspend fun folder(credentials: ClientCredentials, folder: String): List<ServerMediaFile>?

    /**
     * Images and videos anywhere in the user's files whose capture or modification time lies in [from]..[to]
     * (seconds, inclusive), every page.
     */
    suspend fun byTime(credentials: ClientCredentials, from: Long, to: Long): List<ServerMediaFile>
}

/** [BackupLookupService] with android-library's media lookups (android-library#2234). */
@Singleton
class LibraryBackupLookupService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : BackupLookupService {

    override suspend fun folder(credentials: ClientCredentials, folder: String): List<ServerMediaFile>? =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val result = ReadMediaFolderRemoteOperation(folder).execute(clients.nextcloudClient(credentials))
                if (result.code == ResultCode.FILE_NOT_FOUND) null else result.dataOrThrow().map { it.toFile() }
            }
        }

    override suspend fun byTime(credentials: ClientCredentials, from: Long, to: Long): List<ServerMediaFile> =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val client = clients.nextcloudClient(credentials)
                val files = ArrayList<ServerMediaFile>()
                var query: MediaTimeSearchQuery? = MediaTimeSearchQuery(from = from, to = to, pageSize = PAGE_SIZE)
                while (query != null) {
                    @Suppress("DEPRECATION")
                    val page = SearchMediaByTimeRemoteOperation(query).execute(client).dataOrThrow()
                    page.entries.mapTo(files) { it.toFile() }
                    query = page.nextOffset?.let { query?.copy(offset = it) }
                }
                // Offset paging can repeat a file when the server's order of equal times shifts between pages.
                files.distinctBy { it.fileId }
            }
        }

    private fun PhotoEntry.toFile() = ServerMediaFile(
        fileId = fileId,
        path = remotePath,
        mimeType = mimeType,
        size = size ?: 0,
        etag = etag,
        lastModified = lastModified,
        originalDateTime = originalDateTime,
        checksums = checksums.orEmpty(),
        width = width,
        height = height,
    )

    private companion object {
        const val PAGE_SIZE = 1000
    }
}
