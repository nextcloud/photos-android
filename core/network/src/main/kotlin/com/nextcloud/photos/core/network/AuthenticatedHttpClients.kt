/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One OkHttp client per account for previews (Coil) and video (Media3, SPEC §5.4): built from android-library's client,
 * so certificates the user trusted apply, with Basic auth for own logins; for SSO accounts every request goes through
 * the Files app. Clients share android-library's connection pool and are cached per credentials.
 */
@Singleton
class AuthenticatedHttpClients @Inject constructor(private val clients: NextcloudClientFactory) {
    private val cache = ConcurrentHashMap<ClientCredentials, OkHttpClient>()

    fun client(credentials: ClientCredentials): OkHttpClient = cache.getOrPut(credentials) {
        val base = clients.nextcloudClient(credentials).client
        when (credentials) {
            is ClientCredentials.Basic -> {
                val header = Credentials.basic(credentials.loginName, credentials.appPassword)
                base.newBuilder().addInterceptor(
                    Interceptor { chain ->
                        val request = chain.request()
                        // Only for this account's server, never for redirects elsewhere.
                        val ownServer = request.url.toString().startsWith(credentials.serverUrl)
                        chain.proceed(
                            if (ownServer) request.newBuilder().header(AUTHORIZATION, header).build() else request,
                        )
                    },
                ).build()
            }

            is ClientCredentials.Sso -> base
        }
    }

    /** Forget cached clients, for example after the app password changed. */
    fun invalidate() = cache.clear()

    private companion object {
        const val AUTHORIZATION = "Authorization"
    }
}
