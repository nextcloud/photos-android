/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login

import com.nextcloud.android.common.ui.login.LoginFlowV2Client
import com.nextcloud.android.common.ui.login.model.LoginFlowCredentials
import com.nextcloud.android.common.ui.login.model.LoginFlowStart
import com.nextcloud.photos.core.network.LoginFlowService
import com.nextcloud.photos.core.network.LoginFlowSession
import javax.inject.Inject

/** Connects the android-common login UI to the android-library Login Flow v2 operations (SPEC §5.1). */
class LibraryLoginFlowClient @Inject constructor(private val service: LoginFlowService) : LoginFlowV2Client {

    override suspend fun start(serverUrl: String): LoginFlowStart {
        val session = service.start(serverUrl)
        return LoginFlowStart(
            loginUrl = session.loginUrl,
            pollEndpoint = session.pollEndpoint,
            pollToken = session.pollToken,
        )
    }

    override suspend fun poll(start: LoginFlowStart): LoginFlowCredentials? {
        val grant = service.poll(LoginFlowSession(start.loginUrl, start.pollEndpoint, start.pollToken)) ?: return null
        return LoginFlowCredentials(
            server = grant.serverUrl,
            loginName = grant.loginName,
            appPassword = grant.appPassword,
        )
    }
}
