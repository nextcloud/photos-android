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
import com.nextcloud.photos.core.model.AlbumCollaborator.Type
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Album sharing (SH-1, SH-2) against a real Nextcloud with Photos from scripts/test-server.sh (users admin and bob,
 * group family); skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class AlbumSharingServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val album = "Shared album ä & ${System.nanoTime()}"
    private lateinit var service: LibraryAlbumService
    private lateinit var admin: ClientCredentials
    private lateinit var bob: ClientCredentials.Basic

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryAlbumService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        bob = ClientCredentials.Basic(serverUrl, "bob", "bob", BOB_PASSWORD)
        runBlocking { service.create(admin, album, null) }
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        runCatching { service.delete(admin, album) }
        Unit
    }

    @Test
    fun searchFindsUsersAndGroupsButNotTheUser() = runTest {
        val users = service.searchSharees(admin, "bob")
        assertTrue(users.toString(), AlbumCollaborator("bob", "Bob Example", Type.USER) in users)

        val groups = service.searchSharees(admin, "fam")
        assertTrue(groups.toString(), groups.any { it.id == "family" && it.type == Type.GROUP })

        assertTrue(service.searchSharees(admin, "admin").none { it.type == Type.USER && it.id == "admin" })
    }

    @Test
    fun sharesWithAUserAndAGroupWhoSeeTheAlbum() = runTest {
        val bobUser = service.searchSharees(admin, "bob").first { it.id == "bob" }
        val family = service.searchSharees(admin, "family").first { it.id == "family" }
        service.add(admin, album, "/Photos/Frog.jpg")

        service.setCollaborators(admin, album, listOf(bobUser, family))

        val shared = service.album(admin, album).collaborators
        assertEquals(setOf("USER:bob", "GROUP:family"), shared.map { it.key }.toSet())
        // Bob sees it among the albums shared with him, named "<title> (<owner>)".
        assertTrue(sharedAlbumsOf(bob).contains("$album (admin)"))

        service.setCollaborators(admin, album, emptyList())
        assertTrue(service.album(admin, album).collaborators.isEmpty())
        assertFalse(sharedAlbumsOf(bob).contains("$album (admin)"))
    }

    @Test
    fun publicLinkIsMadeReadBackOpensAndIsRemoved() = runTest {
        service.add(admin, album, "/Photos/Frog.jpg")

        service.setCollaborators(admin, album, listOf(AlbumCollaborator.newLink()))

        val token = service.album(admin, album).collaborators.single { it.type == Type.LINK }.id
        assertEquals(LINK_TOKEN_LENGTH, token.length)
        // Anyone can read it, without an account (photos-server-api.md §7.3).
        assertEquals(MULTI_STATUS, publicPropfind(token))
        // The page people open.
        assertEquals(OK, get("$serverUrl/index.php/apps/photos/public/$token"))

        service.setCollaborators(admin, album, emptyList())
        assertTrue(service.album(admin, album).collaborators.isEmpty())
        assertEquals(NOT_FOUND, publicPropfind(token))
    }

    @Test
    fun anUnknownUserIsRefused() = runTest {
        val unknown = AlbumCollaborator("nobody-${System.nanoTime()}", "Nobody", Type.USER)

        assertThrows(NetworkException::class.java) {
            runBlocking { service.setCollaborators(admin, album, listOf(unknown)) }
        }
        assertTrue(service.album(admin, album).collaborators.isEmpty())
    }

    private val http = OkHttpClient()

    private fun sharedAlbumsOf(user: ClientCredentials.Basic): List<String> {
        val request = Request.Builder()
            .url("$serverUrl/remote.php/dav/photos/${user.userId}/sharedalbums/")
            .method("PROPFIND", null)
            .header("Depth", "1")
            .header("Authorization", Credentials.basic(user.loginName, user.appPassword))
            .build()
        val body = http.newCall(request).execute().use { it.body.string() }
        return HREF.findAll(body).map { java.net.URLDecoder.decode(it.groupValues[1], "UTF-8").trimEnd('/') }
            .map { it.substringAfterLast('/') }.toList()
    }

    private fun publicPropfind(token: String): Int {
        val request = Request.Builder()
            .url("$serverUrl/remote.php/dav/photospublic/$token/")
            .method("PROPFIND", null)
            .header("Depth", "0")
            .header("Authorization", Credentials.basic(token, ""))
            .build()
        return http.newCall(request).execute().use { it.code }
    }

    private fun get(url: String): Int = http.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    private companion object {
        const val BOB_PASSWORD = "bob-Photos-2026"
        const val LINK_TOKEN_LENGTH = 32
        const val OK = 200
        const val MULTI_STATUS = 207
        const val NOT_FOUND = 404
        val HREF = Regex("<d:href>([^<]*)</d:href>")
    }
}
