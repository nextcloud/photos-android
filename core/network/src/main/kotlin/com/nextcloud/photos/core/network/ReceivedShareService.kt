/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.photos.core.model.ReceivedShare
import com.owncloud.android.lib.resources.shares.GetSharesRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The shares others made with the user (files_sharing `shared_with_me`), for partner sharing (SH-8). */
interface ReceivedShareService {
    suspend fun sharedWithMe(credentials: ClientCredentials): List<ReceivedShare>
}

/** On `NextcloudClient` (android-library#2252), so single sign-on accounts work too. */
@Singleton
class LibraryReceivedShareService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : ReceivedShareService {
    override suspend fun sharedWithMe(credentials: ClientCredentials): List<ReceivedShare> = certificates.retrying {
        withContext(Dispatchers.IO) {
            GetSharesRemoteOperation(true).execute(clients.nextcloudClient(credentials)).dataOrThrow().map { share ->
                ReceivedShare(
                    path = share.path.orEmpty().let { if (share.isFolder) it.trimEnd('/').ifEmpty { "/" } else it },
                    isFolder = share.isFolder,
                    shareType = share.shareType?.value ?: -1,
                    ownerId = share.userId.orEmpty(),
                    ownerDisplayName = share.ownerDisplayName?.takeIf { it.isNotBlank() } ?: share.userId.orEmpty(),
                )
            }
        }
    }
}
