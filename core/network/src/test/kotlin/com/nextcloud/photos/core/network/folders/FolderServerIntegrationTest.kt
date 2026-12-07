/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.folders

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Folders and "Shared with you" (FS-1, FS-2) against a real Nextcloud with Photos from scripts/test-server.sh: admin's
 * own folder with a subfolder of photos and one without, and a folder bob shares with admin. Skipped unless
 * -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class FolderServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val stamp = System.nanoTime()
    private val own = "/Folders IT $stamp"
    private val shared = "/Bob's folder $stamp"
    private lateinit var service: LibraryFolderService
    private lateinit var admin: ClientCredentials.Basic
    private lateinit var bob: ClientCredentials.Basic
    private val http = OkHttpClient()
    private val photo = javaClass.getResource("/media/exif_tokyo.jpg")!!.readBytes()

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryFolderService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        bob = ClientCredentials.Basic(serverUrl, "bob", "bob", BOB_PASSWORD)
        dav(admin, "MKCOL", own)
        dav(admin, "MKCOL", "$own/Trip")
        dav(admin, "MKCOL", "$own/Notes")
        dav(admin, "PUT", "$own/top.jpg", photo.toRequestBody())
        dav(admin, "PUT", "$own/Trip/a.jpg", photo.toRequestBody())
        dav(admin, "PUT", "$own/Notes/notes.txt", "notes".toRequestBody())
        dav(bob, "MKCOL", shared)
        dav(bob, "PUT", "$shared/b.jpg", photo.toRequestBody())
        val share = FormBody.Builder().add("path", shared).add("shareType", "0").add("shareWith", "admin").build()
        call(bob, Request.Builder().url("$serverUrl/ocs/v2.php/apps/files_sharing/api/v1/shares").post(share))
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        runCatching { dav(admin, "DELETE", own) }
        runCatching { dav(bob, "DELETE", shared) }
    }

    @Test
    fun ownFoldersShowSubfoldersWithMediaAndTheirPhotos() = runTest {
        val content = service.content(admin, own, shared = false)

        assertEquals(own, content.folder.path)
        assertEquals(listOf("$own/Trip"), content.subfolders.map { it.path })
        assertNull(content.subfolders.single().mountType)
        val top = content.photos.single()
        assertEquals("$own/top.jpg", top.path)
        assertEquals("image/jpeg", top.mimeType)
        assertTrue(top.width != null && top.originalDateTime != null)
        // Bob's folder is not among admin's own folders.
        assertTrue(service.content(admin, "/", shared = false).subfolders.none { it.path == shared })
    }

    @Test
    fun foldersSharedWithTheUserComeWithWhoSharedThem() = runTest {
        val root = service.content(admin, "/", shared = true)

        val bobs = root.subfolders.single { it.path == shared }
        assertEquals("shared", bobs.mountType)
        assertEquals("bob", bobs.ownerId)
        assertEquals("Bob Example", bobs.ownerName)
        assertTrue(root.subfolders.none { it.path == own })
        val inside = service.content(admin, shared, shared = true)
        assertEquals(listOf("$shared/b.jpg"), inside.photos.map { it.path })
        assertEquals("shared", inside.photos.single().mountType)
    }

    @Test
    fun aMissingFolderFailsWithNotFound() {
        val error = assertThrows(NetworkException::class.java) {
            runBlocking { service.content(admin, "$own/gone", shared = false) }
        }
        assertEquals(NOT_FOUND, error.httpStatus)
    }

    private fun dav(user: ClientCredentials.Basic, method: String, path: String, body: RequestBody? = null) {
        val encoded = path.split('/').joinToString("/") { Uri.encode(it) }
        val url = "$serverUrl/remote.php/dav/files/${user.userId}$encoded"
        call(user, Request.Builder().url(url).method(method, body))
    }

    private fun call(user: ClientCredentials.Basic, request: Request.Builder) {
        val built = request.header("Authorization", Credentials.basic(user.loginName, user.appPassword))
            .header("OCS-APIRequest", "true")
            .build()
        http.newCall(built).execute().use { check(it.isSuccessful) { "${built.method} ${built.url}: ${it.code}" } }
    }

    private companion object {
        const val BOB_PASSWORD = "bob-Photos-2026"
        const val NOT_FOUND = 404
    }
}
