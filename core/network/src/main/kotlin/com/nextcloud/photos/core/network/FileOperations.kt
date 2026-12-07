/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.CreateFolderRemoteOperation
import com.nextcloud.android.lib.resources.files.DeleteFileRemoteOperation
import com.nextcloud.android.lib.resources.files.MoveRemoteOperation
import com.nextcloud.android.lib.resources.files.SetFavoriteRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Writes to files, on android-library's NextcloudClient so they also work for SSO accounts (android-library#2229). */
interface FileOperations {
    suspend fun setFavorite(credentials: ClientCredentials, path: String, favorite: Boolean)

    /** Moves the file to the server's trash bin; with [etag], only if the file did not change (If-Match). */
    suspend fun delete(credentials: ClientCredentials, path: String, etag: String?)

    /**
     * Moves the file at [source] to [target] without overwriting anything (`Overwrite: F`): a taken [target] fails
     * with 412. Missing parent folders of [target] are created (on a 409, then the move is tried again), as the web app
     * does when it archives (SPEC §7.13).
     */
    suspend fun move(credentials: ClientCredentials, source: String, target: String)
}

@Singleton
class LibraryFileOperations @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : FileOperations {

    override suspend fun setFavorite(credentials: ClientCredentials, path: String, favorite: Boolean) {
        run { SetFavoriteRemoteOperation(path, favorite).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun delete(credentials: ClientCredentials, path: String, etag: String?) {
        run { DeleteFileRemoteOperation(path, etag).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun move(credentials: ClientCredentials, source: String, target: String) {
        val client = clients.nextcloudClient(credentials)
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val first = MoveRemoteOperation(source, target).execute(client)
                val result = if (first.httpCode == HTTP_CONFLICT) {
                    val parent = target.substringBeforeLast('/', "")

                    @Suppress("DEPRECATION")
                    val created = CreateFolderRemoteOperation(parent).execute(client)
                    if (!created.isSuccess) throw created.toNetworkException()
                    @Suppress("DEPRECATION")
                    MoveRemoteOperation(source, target).execute(client)
                } else {
                    first
                }
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
    }

    private suspend fun run(block: () -> com.owncloud.android.lib.common.operations.RemoteOperationResult<Unit>) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val result = block()
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
}

private const val HTTP_CONFLICT = 409
