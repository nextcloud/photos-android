/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.content.Context
import android.net.Uri
import com.nextcloud.common.NextcloudClient
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.OwnCloudClientFactory
import com.owncloud.android.lib.common.OwnCloudCredentialsFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.Credentials
import javax.inject.Inject
import javax.inject.Singleton

/** Creates android-library clients for an account. Every server call of the app goes through these (SPEC §2). */
@Singleton
class NextcloudClientFactory @Inject constructor(@param:ApplicationContext private val context: Context) {
    /** OkHttp-based client for the newer operations. */
    fun nextcloudClient(credentials: ClientCredentials): NextcloudClient = when (credentials) {
        is ClientCredentials.Basic -> NextcloudClient(
            Uri.parse(credentials.serverUrl),
            credentials.userId,
            Credentials.basic(credentials.loginName, credentials.appPassword),
            context,
        )
    }

    /** Jackrabbit-based client for operations that still need it (for example remote wipe). */
    fun ownCloudClient(credentials: ClientCredentials): OwnCloudClient = when (credentials) {
        is ClientCredentials.Basic -> OwnCloudClientFactory.createOwnCloudClient(
            Uri.parse(credentials.serverUrl),
            context,
            true,
        )
            .apply {
                setCredentials(
                    OwnCloudCredentialsFactory.newBasicCredentials(credentials.loginName, credentials.appPassword),
                )
                userId = credentials.userId
            }
    }
}
