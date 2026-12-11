/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.ReadTrashbinFileIdsRemoteOperation
import com.nextcloud.android.lib.resources.files.SearchFileIdsRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the server knows about file ids (as iOS `ServerOrphanProbe`, SPEC §7.16 orphaned recipes): which are files
 * the user can reach anywhere in their files, and which are in the trash bin (android-library
 * `SearchFileIdsRemoteOperation` and `ReadTrashbinFileIdsRemoteOperation`).
 */
interface FileIdLookupService {
    /** Which of [fileIds] (at most [MAX_IDS]) are files anywhere in the user's files; throws when it cannot tell. */
    suspend fun existing(credentials: ClientCredentials, fileIds: List<Long>): Set<Long>

    /** Every file id in the user's trash bin, also inside trashed folders; throws when it cannot tell. */
    suspend fun trashed(credentials: ClientCredentials): Set<Long>

    companion object {
        const val MAX_IDS = SearchFileIdsRemoteOperation.MAX_IDS
    }
}

@Singleton
class LibraryFileIdLookupService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : FileIdLookupService {
    override suspend fun existing(credentials: ClientCredentials, fileIds: List<Long>): Set<Long> =
        run(credentials) { SearchFileIdsRemoteOperation(fileIds).execute(it).dataOrThrow() }

    override suspend fun trashed(credentials: ClientCredentials): Set<Long> =
        run(credentials) { ReadTrashbinFileIdsRemoteOperation().execute(it).dataOrThrow() }

    private suspend fun <T> run(
        credentials: ClientCredentials,
        block: (com.nextcloud.common.NextcloudClient) -> T,
    ): T = certificates.retrying {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            block(clients.nextcloudClient(credentials))
        }
    }
}
