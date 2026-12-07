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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Albums shared with the user (SH-3) against a real Nextcloud with Photos from scripts/test-server.sh: bob shares an
 * album with admin, admin adds and removes own photos, reads bob's photo through the album and leaves; and back, admin
 * shares with the group family. Skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class SharedAlbumsServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val album = "Bob's trip ä & ${System.nanoTime()}"
    private val sharedName = "$album (bob)"
    private lateinit var service: LibraryAlbumService
    private lateinit var admin: ClientCredentials.Basic
    private lateinit var bob: ClientCredentials.Basic

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryAlbumService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        bob = ClientCredentials.Basic(serverUrl, "bob", "bob", BOB_PASSWORD)
        runBlocking {
            // The first request of a user copies the sample photos into the account.
            service.albums(bob)
            service.create(bob, album, null)
            service.add(bob, album, "/Photos/Frog.jpg")
            service.setCollaborators(bob, album, listOf(AlbumCollaborator("admin", "admin", Type.USER)))
        }
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        runCatching { service.delete(bob, album) }
        Unit
    }

    @Test
    fun aSharedAlbumIsListedWithItsOwnerAndOthersPhotosHaveNoPath() = runTest {
        val shared = service.sharedAlbums(admin).single { it.name == sharedName }
        assertEquals(listOf(AlbumCollaborator("bob", "Bob Example", Type.USER)), shared.collaborators)
        assertEquals(1, shared.itemCount)
        // Not among admin's own albums.
        assertTrue(service.albums(admin).none { it.name == sharedName })

        val frog = service.items(admin, sharedName, shared = true).single()
        assertEquals("Frog.jpg", frog.name)
        assertNull(frog.ownerPath)
        assertEquals("bob", service.album(admin, sharedName, shared = true).collaborators.single().id)
    }

    @Test
    fun othersPhotosAreReadThroughTheAlbum() = runTest {
        val frog = service.items(admin, sharedName, shared = true).single()

        val url = "$serverUrl/remote.php/dav/photos/admin/sharedalbums/${Uri.encode(sharedName)}/" +
            Uri.encode(frog.childName)
        val (code, bytes) = get(url, admin)
        assertEquals(OK, code)
        assertEquals(frog.size, bytes.toLong())
        // Its preview comes from the Photos app's endpoint (not from /core/preview, which cannot see it).
        assertEquals(OK, get("$serverUrl/index.php/apps/photos/api/v1/preview/${frog.fileId}?x=64&y=64", admin).first)
    }

    @Test
    fun ownPhotosAreAddedAndRemovedOthersAreRefused() = runTest {
        service.albums(admin)
        service.add(admin, sharedName, "/Photos/Steps.jpg", shared = true)

        val steps = service.items(admin, sharedName, shared = true).single { it.name == "Steps.jpg" }
        assertEquals("/Photos/Steps.jpg", steps.ownerPath)
        // Bob sees it in his album.
        assertTrue(service.items(bob, album).any { it.fileId == steps.fileId })
        // A file that is not admin's own can't be added.
        assertThrows(NetworkException::class.java) {
            runBlocking { service.add(admin, sharedName, "/Photos/does-not-exist.jpg", shared = true) }
        }

        service.remove(admin, sharedName, steps.childName, shared = true)
        assertEquals(listOf("Frog.jpg"), service.items(admin, sharedName, shared = true).map { it.name })
    }

    @Test
    fun leavingTakesOutTheAddedPhotosAndBobKeepsTheAlbum() = runTest {
        service.add(admin, sharedName, "/Photos/Steps.jpg", shared = true)

        service.delete(admin, sharedName, shared = true)

        assertTrue(service.sharedAlbums(admin).none { it.name == sharedName })
        assertEquals(listOf("Frog.jpg"), service.items(bob, album).map { it.name })
        assertTrue(service.album(bob, album).collaborators.none { it.id == "admin" })
    }

    @Test
    fun anAlbumSharedWithAGroupReachesItsMembers() = runTest {
        val ownAlbum = "Admin for family ${System.nanoTime()}"
        try {
            service.create(admin, ownAlbum, null)
            val family = service.searchSharees(admin, "family").first { it.id == "family" }
            service.setCollaborators(admin, ownAlbum, listOf(family))

            val shared = service.sharedAlbums(bob).single { it.name == "$ownAlbum (admin)" }
            // The owner, with how bob got it: through a group.
            assertEquals("admin", shared.collaborators.single().id)
            assertEquals(Type.GROUP, shared.collaborators.single().type)
            assertNotNull(service.album(bob, shared.name, shared = true))
        } finally {
            runCatching { service.delete(admin, ownAlbum) }
        }
    }

    private val http = OkHttpClient()

    private fun get(url: String, user: ClientCredentials.Basic): Pair<Int, Int> {
        val request = Request.Builder().url(url)
            .header("Authorization", Credentials.basic(user.loginName, user.appPassword))
            .build()
        return http.newCall(request).execute().use { it.code to (it.body.bytes().size) }
    }

    private companion object {
        const val BOB_PASSWORD = "bob-Photos-2026"
        const val OK = 200
    }
}
