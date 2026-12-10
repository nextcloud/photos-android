/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.owncloud.android.lib.resources.users.DeleteAppPasswordRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** The account's own app password on the server (as iOS's TV log-out, SPEC §9). */
@Singleton
class AppPasswordService @Inject constructor(private val clients: NextcloudClientFactory) {
    /** Deletes the app password on the server (`DELETE /ocs/v2.php/core/apppassword`); false when that failed. */
    suspend fun revoke(credentials: ClientCredentials.Basic): Boolean = withContext(Dispatchers.IO) {
        runCatching { DeleteAppPasswordRemoteOperation().run(clients.nextcloudClient(credentials)).isSuccess }
            .getOrDefault(false)
    }
}
