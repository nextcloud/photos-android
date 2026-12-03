/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.owncloud.android.lib.resources.users.CheckRemoteWipeRemoteOperation
import com.owncloud.android.lib.resources.users.RemoteWipeSuccessRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Remote wipe (as iOS §5.1): the server can ask the app to delete everything of an app password. */
@Singleton
class RemoteWipeService @Inject constructor(private val clients: NextcloudClientFactory) {

    /** True when the server asks this app password to be wiped. Errors count as "no wipe". */
    suspend fun isWipeRequested(credentials: ClientCredentials.Basic): Boolean = withContext(Dispatchers.IO) {
        // The operation reports success exactly when the server answered {"wipe": true}.
        @Suppress("DEPRECATION")
        CheckRemoteWipeRemoteOperation().execute(clients.ownCloudClient(credentials)).isSuccess
    }

    /** Tells the server the wipe is done, so it can delete the app password. */
    suspend fun confirmWipe(credentials: ClientCredentials.Basic): Boolean = withContext(Dispatchers.IO) {
        @Suppress("DEPRECATION")
        RemoteWipeSuccessRemoteOperation(credentials.appPassword).execute(clients.ownCloudClient(credentials)).isSuccess
    }
}
