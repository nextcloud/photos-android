/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.android.common.ui.network.http.NextcloudHttpClient
import com.nextcloud.android.common.ui.network.model.NetworkResult
import com.nextcloud.android.common.ui.share.model.api.recipients.Recipient
import com.nextcloud.android.common.ui.share.model.api.request.AddRecipientRequest
import com.nextcloud.android.common.ui.share.model.api.request.AddSourceRequest
import com.nextcloud.android.common.ui.share.model.api.request.UpdateShareStateRequest
import com.nextcloud.android.common.ui.share.model.api.share.Share
import com.nextcloud.android.common.ui.share.model.api.source.Source
import com.nextcloud.android.common.ui.share.model.api.state.ShareState
import com.nextcloud.android.common.ui.share.repository.ShareRemoteRepository
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * "Share via Nextcloud" (SH-7) against a real Nextcloud from scripts/test-server.sh (users admin and bob), through the
 * android-common share repository on the app's own HTTP client, as the share screen does it.
 *
 * Pending until it runs on Nextcloud 36: skipped unless -Pphotos.testServer=<url> is given and the server has the
 * Sharing app's API (`sharing.api_versions` with "v1"); Nextcloud 33 has only files_sharing. Run it with
 * `NEXTCLOUD_IMAGE=<a Nextcloud 36 image> scripts/test-server.sh` (issue #55).
 */
@RunWith(AndroidJUnit4::class)
class SharingApiServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val http = OkHttpClient()
    private lateinit var repository: ShareRemoteRepository
    private lateinit var fileId: String
    private val created = mutableListOf<String>()

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        assumeTrue("The server has no Sharing API (Nextcloud 36+)", hasSharingApi())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        val base = NextcloudClientFactory(context, SsoAccounts(context)).okHttpClient(admin)
        repository = ShareRemoteRepository(NextcloudHttpClient.create(ShareTarget.serverCredentials(admin), base))
        fileId = fileIdOf("/Photos/Frog.jpg")
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null || !::repository.isInitialized) return@runBlocking
        created.forEach { repository.deleteShare(it) }
    }

    @Test
    fun capabilitiesHaveTheSharingApi() = runTest {
        assertTrue(repository.fetchSharingCapabilities().data().isUnifiedShareEnabled)
    }

    @Test
    fun sharesAPhotoWithBobWhoThenSeesIt() = runTest {
        val bob = repository.fetchRecipients(null, "bob", LIMIT, 0).data()
            .first { it.clazz == Recipient.USER_RECIPIENT_CLASS && it.value == "bob" }

        val share = activeShare(bob.clazz, bob.value)

        assertTrue(share.recipients.any { it.value == "bob" })
        assertTrue(sharesOfFile().any { it.id == share.id })
        assertTrue("bob sees the photo", bobSees("Frog.jpg"))

        repository.deleteShare(share.id).data()
        created -= share.id
        assertTrue(sharesOfFile().none { it.id == share.id })
    }

    @Test
    fun publicLinkOpensWithoutAnAccount() = runTest {
        val share = activeShare(Recipient.TOKEN_RECIPIENT_CLASS, UUID.randomUUID().toString())

        val url = share.customLinkRecipient?.secret?.url
        assertNotNull("The link's address", url)
        http.newCall(Request.Builder().url(url!!).build()).execute().use { assertEquals(HTTP_OK, it.code) }
    }

    /** A draft with the photo as source and one recipient, made active: as the screen's "Send" does it. */
    private suspend fun activeShare(recipientClass: String, value: String): Share {
        val draft = repository.createDraftShare().data().also { created += it.id }
        repository.addShareSource(draft.id, AddSourceRequest(Source.NODE_SOURCE_CLASS, fileId)).data()
        repository.addShareRecipient(draft.id, AddRecipientRequest(recipientClass, value)).data()
        return repository.updateShareState(draft.id, UpdateShareStateRequest(ShareState.ACTIVE)).data()
    }

    private suspend fun sharesOfFile(): List<Share> =
        repository.fetchShares(fileId, filterSourceTypeClass = Source.NODE_SOURCE_CLASS).data()

    private fun <T> NetworkResult<T>.data(): T = when (this) {
        is NetworkResult.Success -> data
        else -> throw AssertionError("Request failed: $this")
    }

    private fun hasSharingApi(): Boolean = http.newCall(
        Request.Builder().url("$serverUrl/ocs/v2.php/cloud/capabilities?format=json")
            .header("OCS-APIRequest", "true")
            .header("Authorization", Credentials.basic("admin", "admin"))
            .build(),
    ).execute().use { response ->
        response.isSuccessful && Regex("\"sharing\":\\{\"api_versions\":\\[[^]]*\"v1\"")
            .containsMatchIn(response.body.string())
    }

    private fun fileIdOf(path: String): String = http.newCall(
        Request.Builder().url("$serverUrl/remote.php/dav/files/admin$path")
            .header("Authorization", Credentials.basic("admin", "admin"))
            .header("Depth", "0")
            .method("PROPFIND", FILE_ID_PROPFIND.toRequestBody("application/xml".toMediaType()))
            .build(),
    ).execute().use { response ->
        Regex("<oc:fileid>(\\d+)</oc:fileid>").find(response.body.string())?.groupValues?.get(1)
            ?: throw AssertionError("No file id for $path")
    }

    private fun bobSees(name: String): Boolean = http.newCall(
        Request.Builder().url("$serverUrl/remote.php/dav/files/bob/")
            .header("Authorization", Credentials.basic("bob", BOB_PASSWORD))
            .header("Depth", "1")
            .method("PROPFIND", null)
            .build(),
    ).execute().use { it.body.string().contains(name) }

    private companion object {
        const val LIMIT = 10
        const val HTTP_OK = 200
        const val BOB_PASSWORD = "bob-Photos-2026"
        const val FILE_ID_PROPFIND =
            """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
                "<d:prop><oc:fileid/></d:prop></d:propfind>"
    }
}
