/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.ServerVersion
import com.nextcloud.photos.core.network.features.FeatureService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs against a real Nextcloud from scripts/test-server.sh; skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class ServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private lateinit var accountService: AccountService
    private lateinit var loginFlowService: LoginFlowService

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        accountService =
            AccountService(context, NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        loginFlowService = LoginFlowService(context, CertificateTrust(context))
    }

    @Test
    fun serverIsSupportedNextcloud() = runTest {
        assertTrue(accountService.serverVersion(serverUrl!!) >= ServerVersion.MINIMUM)
    }

    @Test
    fun validCredentialsReturnUser() = runTest {
        val user = accountService.currentUser(credentials("admin", "admin"))
        assertEquals("admin", user.userId)
    }

    @Test
    fun wrongPasswordIsUnauthorized() {
        val exception = assertThrows(NetworkException::class.java) {
            runBlocking { accountService.currentUser(credentials("admin", "wrong")) }
        }
        assertEquals(NetworkFailure.UNAUTHORIZED, exception.failure)
    }

    @Test
    fun loginFlowStartsAndIsPending() = runTest {
        val session = loginFlowService.start(serverUrl!!)
        assertTrue(session.loginUrl.contains("/login/v2/flow"))
        assertNull(loginFlowService.poll(session))
    }

    @Test
    fun detectsFeaturesOfStockServer() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val features = FeatureService(
            NextcloudClientFactory(context, SsoAccounts(context)),
            CertificateTrust(context),
        ).detect(credentials("admin", "admin"))
        assertTrue(features.version!! >= ServerVersion.MINIMUM)
        assertTrue(features.photosDav)
        assertTrue(features.systemTags)
        assertTrue(features.trashbin)
        assertEquals(listOf("/Photos"), features.photos.sourceFolders)
        assertEquals(ServerFeatures.ConfigSource.INITIAL_STATE, features.configSource)
    }

    @Test
    fun noRemoteWipeForNormalLogin() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(
            RemoteWipeService(
                NextcloudClientFactory(context, SsoAccounts(context)),
            ).isWipeRequested(credentials("admin", "admin")),
        )
    }

    @Test
    fun unreachableServer() {
        val exception = assertThrows(NetworkException::class.java) {
            runBlocking { accountService.serverVersion("http://127.0.0.1:1") }
        }
        assertEquals(NetworkFailure.UNREACHABLE, exception.failure)
    }

    private fun credentials(login: String, password: String) =
        ClientCredentials.Basic(serverUrl = serverUrl!!, userId = login, loginName = login, appPassword = password)
}
