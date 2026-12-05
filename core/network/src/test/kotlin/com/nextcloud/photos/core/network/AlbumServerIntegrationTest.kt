/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
 * Albums (AL-1…AL-5) through android-library against a real Nextcloud with Photos from scripts/test-server.sh; skipped
 * unless -Pphotos.testServer=<url> is given. Uses the sample photos of a new account (/Photos/Frog.jpg, Steps.jpg).
 */
@RunWith(AndroidJUnit4::class)
class AlbumServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val album = "Album test ä & ${System.nanoTime()}"
    private val renamed = "$album renamed"
    private lateinit var service: LibraryAlbumService
    private lateinit var credentials: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryAlbumService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        listOf(album, renamed).forEach { runCatching { service.delete(credentials, it) } }
    }

    @Test
    fun createListAddRenameRemoveDelete() = runTest {
        service.create(credentials, album, location = "Lisbon & Porto")
        assertEquals(405, statusOf { service.create(credentials, album, null) })

        service.add(credentials, album, "/Photos/Frog.jpg")
        service.add(credentials, album, "/Photos/Steps.jpg")
        // Already in the album.
        assertEquals(409, statusOf { service.add(credentials, album, "/Photos/Frog.jpg") })
        // Folders can't be added.
        assertEquals(403, statusOf { service.add(credentials, album, "/Photos") })

        val listed = service.albums(credentials).single { it.name == album }
        assertEquals(2, listed.itemCount)
        assertEquals("Lisbon & Porto", listed.location)
        assertTrue(listed.lastPhotoFileId != null)
        assertTrue(listed.dateStart != null && listed.dateEnd != null)

        service.rename(credentials, album, renamed)
        assertFalse(service.albums(credentials).any { it.name == album })
        val items = service.items(credentials, renamed)
        assertEquals(setOf("/Photos/Frog.jpg", "/Photos/Steps.jpg"), items.map { it.ownerPath }.toSet())
        val frog = items.single { it.name == "Frog.jpg" }
        assertEquals("${frog.fileId}-Frog.jpg", frog.childName)
        assertEquals("user", frog.origin)
        assertEquals("image/jpeg", frog.mimeType)
        assertTrue(frog.etag.isNotEmpty())
        assertTrue(frog.width != null && frog.height != null)

        service.remove(credentials, renamed, frog.childName)
        assertEquals(404, statusOf { service.remove(credentials, renamed, frog.childName) })
        assertEquals(listOf("Steps.jpg"), service.items(credentials, renamed).map { it.name })

        service.delete(credentials, renamed)
        assertFalse(service.albums(credentials).any { it.name == renamed })
        assertEquals(404, statusOf { service.delete(credentials, renamed) })
    }

    @Test
    fun renameOntoAnotherAlbumIsRefused() = runTest {
        service.create(credentials, album, null)
        service.create(credentials, renamed, null)

        assertEquals(412, statusOf { service.rename(credentials, album, renamed) })
    }

    private fun statusOf(block: suspend () -> Unit): Int? =
        assertThrows(NetworkException::class.java) { runBlocking { block() } }.httpStatus
}
