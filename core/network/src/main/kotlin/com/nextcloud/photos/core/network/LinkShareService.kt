/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.owncloud.android.lib.resources.shares.CreateShareRemoteOperation
import com.owncloud.android.lib.resources.shares.OCShare
import com.owncloud.android.lib.resources.shares.ShareType
import com.owncloud.android.lib.resources.shares.UpdateShareRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Public links of files and folders (files_sharing, the stock sharing of every Nextcloud). */
interface LinkShareService {
    /**
     * A read-only public link of [path] with [note] (shown on the public page) and [label] (shown in the web app's
     * Sharing tab); returns the link. Fails where the server allows no public links (or enforces a password).
     */
    suspend fun createPublicLink(credentials: ClientCredentials, path: String, note: String?, label: String?): String
}

@Singleton
class LibraryLinkShareService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : LinkShareService {
    override suspend fun createPublicLink(
        credentials: ClientCredentials,
        path: String,
        note: String?,
        label: String?,
    ): String = certificates.retrying {
        withContext(Dispatchers.IO) {
            val client = clients.ownCloudClient(credentials)

            @Suppress("DEPRECATION")
            val result = CreateShareRemoteOperation(
                path,
                ShareType.PUBLIC_LINK,
                "",
                false,
                "",
                OCShare.READ_PERMISSION_FLAG,
                true,
                note.orEmpty(),
                null,
            ).execute(client)
            val share = result.resultData?.firstOrNull()
            if (!result.isSuccess || share == null) throw result.toNetworkException()
            if (!label.isNullOrEmpty()) {
                // The label is set afterwards (as the Files app does); a link without it is fine.
                @Suppress("DEPRECATION")
                UpdateShareRemoteOperation(share.remoteId).apply { setLabel(label) }.execute(client)
            }
            share.shareLink ?: throw result.toNetworkException()
        }
    }
}
