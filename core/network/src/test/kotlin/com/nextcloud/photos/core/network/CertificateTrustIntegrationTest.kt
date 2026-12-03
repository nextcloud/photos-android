/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.ServerVersion
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Trust this certificate?" against the self-signed HTTPS proxy of scripts/test-server.sh; skipped unless
 * -Pphotos.testServerTls=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class CertificateTrustIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServerTls")?.takeIf { it.isNotBlank() }

    @Test
    fun declineThenTrustThenRemember() = runBlocking {
        assumeTrue("No TLS test server (-Pphotos.testServerTls)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trust = CertificateTrust(context)
        val service = AccountService(context, NextcloudClientFactory(context, SsoAccounts(context)), trust)

        // Declined: the call fails with the certificate attached.
        val decline = launch(Dispatchers.Default) { trust.pending.filterNotNull().first().also { trust.answer(false) } }
        val failure = runCatching { service.serverVersion(serverUrl!!) }.exceptionOrNull() as NetworkException
        decline.join()
        assertEquals(NetworkFailure.UNTRUSTED_CERTIFICATE, failure.failure)
        assertNotNull(failure.certificate)

        // Trusted: the dialog shows the fingerprint, then the request is retried and succeeds.
        var shownFingerprint: String? = null
        val accept = launch(Dispatchers.Default) {
            shownFingerprint = trust.pending.filterNotNull().first().sha256
            trust.answer(true)
        }
        assertTrue(service.serverVersion(serverUrl!!) >= ServerVersion.MINIMUM)
        accept.join()
        assertEquals(CertificateDetails.of(failure.certificate!!).sha256, shownFingerprint)

        // Remembered: no second question.
        assertTrue(service.serverVersion(serverUrl) >= ServerVersion.MINIMUM)
        assertNull(trust.pending.value)
    }
}
