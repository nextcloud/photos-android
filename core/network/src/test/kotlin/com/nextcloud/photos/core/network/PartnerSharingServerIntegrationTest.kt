/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.LibraryPhotoIndexService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Partner sharing (SH-8) against a real Nextcloud from scripts/test-server.sh: bob shares a folder with admin, who
 * finds it among the folders shared with them and indexes its photos with the timeline's SEARCH; skipped unless
 * -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class PartnerSharingServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val folder = "/Partner e2e ${System.nanoTime()}"
    private val http = OkHttpClient()
    private lateinit var shares: LibraryReceivedShareService
    private lateinit var index: LibraryPhotoIndexService
    private lateinit var admin: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        shares = LibraryReceivedShareService(clients, CertificateTrust(context))
        index = LibraryPhotoIndexService(clients, CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        asBob("MKCOL", folder)
        asBob("PUT", "$folder/IMG_1.jpg", TINY_JPEG)
        val share = Request.Builder()
            .url("$serverUrl/ocs/v2.php/apps/files_sharing/api/v1/shares")
            .header("Authorization", Credentials.basic(BOB, BOB_PASSWORD))
            .header("OCS-APIRequest", "true")
            .post(FormBody.Builder().add("path", folder).add("shareType", "0").add("shareWith", "admin").build())
            .build()
        http.newCall(share).execute().use { check(it.isSuccessful) { "Share: HTTP ${it.code}" } }
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        asBob("DELETE", folder)
    }

    @Test
    fun aFolderSharedWithTheUserIsListedAndIndexed() = runTest {
        val received = shares.sharedWithMe(admin).single { it.path == folder }

        assertTrue(received.isFolder)
        assertEquals(0, received.shareType)
        assertEquals(BOB, received.ownerId)
        assertEquals("Bob Example", received.ownerDisplayName)

        // The timeline's SEARCH reads it like a timeline folder (no change on the server).
        val page = index.page(
            admin,
            received.path,
            PhotosConfig.DEFAULT_IMAGE_MIMES,
            IndexQuery.All,
            null,
            PAGE,
        )
        assertEquals(listOf("$folder/IMG_1.jpg"), page.items.map { it.path })
    }

    private fun asBob(method: String, path: String, body: ByteArray? = null) {
        val request = Request.Builder()
            .url("$serverUrl/remote.php/dav/files/$BOB" + path.split('/').joinToString("/") { Uri.encode(it) })
            .header("Authorization", Credentials.basic(BOB, BOB_PASSWORD))
            .method(method, body?.toRequestBody())
            .build()
        http.newCall(request).execute().close()
    }

    private companion object {
        const val BOB = "bob"
        const val BOB_PASSWORD = "bob-Photos-2026"
        const val PAGE = 100

        /** A 1×1 JPEG. */
        val TINY_JPEG: ByteArray = java.util.Base64.getDecoder().decode(
            "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////" +
                "////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=",
        )
    }
}
