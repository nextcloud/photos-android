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
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.network.sso.SsoInterceptor
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.OwnCloudClientFactory
import com.owncloud.android.lib.common.OwnCloudCredentialsFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/** Creates android-library clients for an account. Every server call of the app goes through these (SPEC §2). */
@Singleton
class NextcloudClientFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val ssoAccounts: SsoAccounts,
) {
    /** OkHttp-based client for the newer operations. */
    fun nextcloudClient(credentials: ClientCredentials): NextcloudClient = when (credentials) {
        is ClientCredentials.Basic -> NextcloudClient(
            Uri.parse(credentials.serverUrl),
            credentials.userId,
            Credentials.basic(credentials.loginName, credentials.appPassword),
            context,
        )

        is ClientCredentials.Sso -> NextcloudClient(
            Uri.parse(credentials.serverUrl),
            credentials.userId,
            // The Files app authenticates; the interceptor drops this header.
            "",
            OkHttpClient.Builder()
                .addInterceptor(SsoInterceptor({ ssoAccounts.api(credentials.ssoAccountName) }, credentials.serverUrl))
                .build(),
            context,
        )
    }

    /**
     * The OkHttp client under [nextcloudClient], for libraries that make their own requests (the android-common share
     * screen): certificate trust as for the app's own calls, and for SSO accounts the requests go through the Files
     * app (the interceptor drops the Authorization header these libraries set).
     */
    fun okHttpClient(credentials: ClientCredentials): OkHttpClient = nextcloudClient(credentials).client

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

        is ClientCredentials.Sso -> throw NetworkException(NetworkFailure.OTHER, "Not available for SSO accounts")
    }
}
