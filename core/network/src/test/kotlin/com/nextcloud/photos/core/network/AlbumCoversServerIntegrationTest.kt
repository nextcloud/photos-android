/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.features.FeatureService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared covers file (AL-7, SPEC §11) and the album features of stock Photos (AL-1, AL-3) against the Nextcloud 33
 * of scripts/test-server.sh; skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class AlbumCoversServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val folder = "/.nextcloud-photos-test-${System.nanoTime()}"
    private val path = "$folder/album-covers.json"
    private val album = "Covers test ${System.nanoTime()}"
    private lateinit var clients: NextcloudClientFactory
    private lateinit var certificates: CertificateTrust
    private lateinit var files: LibrarySharedFileService
    private lateinit var albums: LibraryAlbumService
    private lateinit var credentials: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        clients = NextcloudClientFactory(context, SsoAccounts(context))
        certificates = CertificateTrust(context)
        files = LibrarySharedFileService(clients, certificates)
        albums = LibraryAlbumService(clients, certificates)
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        runCatching { albums.delete(credentials, album) }
        runCatching {
            val client = clients.nextcloudClient(credentials)
            com.nextcloud.android.lib.resources.files.DeleteFileRemoteOperation(folder, null).execute(client)
        }
        Unit
    }

    @Test
    fun readModifyWriteWithEtags() = runTest {
        assertNull(files.read(credentials, path))

        // The first version: only while there is none; the missing folder is made.
        val first = files.write(credentials, path, """{"version":1,"albums":{}}""".toByteArray(), ifMatch = null)
        assertNotNull(first)
        assertEquals(412, statusOf { files.write(credentials, path, "{}".toByteArray(), ifMatch = null) })

        val read = files.read(credentials, path)!!
        assertEquals(first, read.etag)
        assertEquals("""{"version":1,"albums":{}}""", read.data.decodeToString())

        // Over the version read: fine once, then that version is gone (another device's write looks the same).
        val second = files.write(credentials, path, """{"version":1,"albums":{"own:A":{}}}""".toByteArray(), first)
        assertNotEquals(first, second)
        assertEquals(412, statusOf { files.write(credentials, path, "{}".toByteArray(), ifMatch = first) })
        assertEquals("""{"version":1,"albums":{"own:A":{}}}""", files.read(credentials, path)!!.data.decodeToString())
    }

    @Test
    fun stockPhotosHasNoCoverDescriptionOrChangeTimes() = runTest {
        albums.create(credentials, album, null)

        val features = FeatureService(clients, certificates).detect(credentials)
        assertFalse(features.albumCover)
        assertFalse(features.albumDescription)
        assertFalse(features.albumLastModified)
        // Stock Photos 33 keeps the sort orders in the browser, not in the user settings.
        assertNull(features.photos.albumsSortOrder)

        val listed = albums.albums(credentials).single { it.name == album }
        assertNull(listed.coverFileId)
        assertNull(listed.lastModified)
        // Stock Photos takes a description (WebDAV keeps it as a dead property) but never answers it: the app hides
        // the description there (AL-7 needs the extended API).
        albums.update(credentials, album, location = "Lisbon", description = "Summer")
        val updated = albums.albums(credentials).single { it.name == album }
        assertEquals("Lisbon", updated.location)
        assertNull(updated.description)
    }

    private fun statusOf(block: suspend () -> Unit): Int? =
        assertThrows(NetworkException::class.java) { runBlocking { block() } }.httpStatus
}
