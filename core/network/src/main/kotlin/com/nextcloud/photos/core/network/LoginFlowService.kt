/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.content.Context
import com.nextcloud.android.lib.resources.login.PollLoginFlowV2RemoteOperation
import com.nextcloud.android.lib.resources.login.StartLoginFlowV2RemoteOperation
import com.nextcloud.android.lib.resources.login.model.LoginFlowV2PollResult
import com.nextcloud.common.PlainClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A started Login Flow v2 (SPEC §5.1). */
data class LoginFlowSession(val loginUrl: String, val pollEndpoint: String, val pollToken: String) {
    override fun toString(): String = "LoginFlowSession(loginUrl=$loginUrl, pollEndpoint=$pollEndpoint)"
}

/** What Login Flow v2 hands back once the user granted access in the browser. */
data class LoginGrant(val serverUrl: String, val loginName: String, val appPassword: String) {
    override fun toString(): String = "LoginGrant(serverUrl=$serverUrl, loginName=$loginName, appPassword=***)"
}

/** Login Flow v2 through the android-library operations (no credentials needed yet). */
@Singleton
class LoginFlowService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val certificates: CertificateTrust,
) {

    private val client by lazy { PlainClient(context) }

    suspend fun start(serverUrl: String): LoginFlowSession = certificates.retrying { startOnce(serverUrl) }

    private suspend fun startOnce(serverUrl: String): LoginFlowSession = withContext(Dispatchers.IO) {
        val session = StartLoginFlowV2RemoteOperation(serverUrl).execute(client).dataOrThrow()
        LoginFlowSession(session.loginUrl, session.pollEndpoint, session.pollToken)
    }

    /** One poll; null while the user has not granted access yet. */
    suspend fun poll(session: LoginFlowSession): LoginGrant? = withContext(Dispatchers.IO) {
        val result = PollLoginFlowV2RemoteOperation(
            session.pollEndpoint,
            session.pollToken,
        ).execute(client).dataOrThrow()
        when (result) {
            LoginFlowV2PollResult.Pending -> null

            is LoginFlowV2PollResult.Granted -> with(result.credentials) {
                LoginGrant(serverUrl = server, loginName = loginName, appPassword = appPassword)
            }
        }
    }
}
