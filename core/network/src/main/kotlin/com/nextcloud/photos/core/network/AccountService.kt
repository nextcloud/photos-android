/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.content.Context
import android.net.Uri
import com.nextcloud.photos.core.model.ServerVersion
import com.owncloud.android.lib.common.OwnCloudClientFactory
import com.owncloud.android.lib.resources.status.GetStatusRemoteOperation
import com.owncloud.android.lib.resources.status.OwnCloudVersion
import com.owncloud.android.lib.resources.users.GetUserInfoRemoteOperation
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The signed-in user as the server reports it. */
data class RemoteUser(val userId: String, val displayName: String)

/** Server checks and user lookup used while signing in. */
@Singleton
class AccountService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) {
    /** The server version from status.php; fails with [NetworkFailure.NOT_NEXTCLOUD] for anything else. */
    suspend fun serverVersion(serverUrl: String): ServerVersion = certificates.retrying { serverVersionOnce(serverUrl) }

    private suspend fun serverVersionOnce(serverUrl: String): ServerVersion = withContext(Dispatchers.IO) {
        val client = OwnCloudClientFactory.createOwnCloudClient(Uri.parse(serverUrl), context, true)

        @Suppress("DEPRECATION")
        val result = GetStatusRemoteOperation(context).execute(client)
        if (!result.isSuccess) throw result.toNetworkException()
        // This operation still returns its values in the legacy data list: [version, extendedSupport]
        @Suppress("DEPRECATION")
        val version = result.data?.firstOrNull() as? OwnCloudVersion
            ?: throw NetworkException(NetworkFailure.NOT_NEXTCLOUD)
        ServerVersion.parse(version.version) ?: throw NetworkException(NetworkFailure.NOT_NEXTCLOUD)
    }

    /** Checks the credentials and returns the user id (which may differ from the login name) and display name. */
    suspend fun currentUser(credentials: ClientCredentials): RemoteUser =
        certificates.retrying { currentUserOnce(credentials) }

    private suspend fun currentUserOnce(credentials: ClientCredentials): RemoteUser = withContext(Dispatchers.IO) {
        val info = GetUserInfoRemoteOperation().execute(clients.nextcloudClient(credentials)).dataOrThrow()
        val userId = info.id ?: throw NetworkException(NetworkFailure.OTHER, "No user id")
        RemoteUser(userId = userId, displayName = info.displayName?.takeIf { it.isNotBlank() } ?: userId)
    }
}
