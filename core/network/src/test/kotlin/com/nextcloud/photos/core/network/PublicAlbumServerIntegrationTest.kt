/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The public album viewer (SH-6) against a real Nextcloud with Photos from scripts/test-server.sh: an album with a
 * public link read without an account, its previews and originals; skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class PublicAlbumServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val album = "Public album ä & ${System.nanoTime()}"
    private lateinit var albums: LibraryAlbumService
    private lateinit var service: LibraryPublicAlbumService
    private lateinit var admin: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        val certificates = CertificateTrust(context)
        albums = LibraryAlbumService(clients, certificates)
        service = LibraryPublicAlbumService(clients, AuthenticatedHttpClients(clients), certificates)
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        runBlocking { albums.create(admin, album, null) }
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        runCatching { albums.delete(admin, album) }
        Unit
    }

    @Test
    fun albumPreviewsAndOriginalsOpenWithoutAnAccount() = runTest {
        albums.add(admin, album, "/Photos/Frog.jpg")
        albums.setCollaborators(admin, album, listOf(AlbumCollaborator.newLink()))
        val token = albums.album(admin, album).collaborators.single { it.type == AlbumCollaborator.Type.LINK }.id

        val public = service.album(serverUrl!!, token)

        assertEquals(album, public.title)
        val frog = public.photos.single()
        assertEquals("Frog.jpg", frog.name)
        assertEquals("image/jpeg", frog.mimeType)
        assertTrue(frog.captureTime > 0)
        val client = service.client(serverUrl, token)
        val preview = client.newCall(
            Request.Builder().url(service.previewUrl(serverUrl, token, frog.fileId, 256)).build(),
        )
            .execute().use { it.code to it.header("Content-Type") }
        assertEquals(OK to "image/jpeg", preview)
        val original = client.newCall(
            Request.Builder().url(service.originalUrl(serverUrl, token, frog.childName)).build(),
        )
            .execute().use { it.code to it.body.bytes().size }
        assertEquals(OK, original.first)
        assertTrue(original.second > 0)

        // A removed link: the album is gone for the public.
        albums.setCollaborators(admin, album, emptyList())
        val error = assertThrows(NetworkException::class.java) { runBlocking { service.album(serverUrl, token) } }
        assertEquals(NOT_FOUND, error.httpStatus)
    }

    @Test
    fun unknownLinkIsNotFound() = runTest {
        val error = assertThrows(NetworkException::class.java) {
            runBlocking { service.album(serverUrl!!, "NoSuchToken0000000000000000000000") }
        }
        assertEquals(NOT_FOUND, error.httpStatus)
    }

    private companion object {
        const val OK = 200
        const val NOT_FOUND = 404
    }
}
