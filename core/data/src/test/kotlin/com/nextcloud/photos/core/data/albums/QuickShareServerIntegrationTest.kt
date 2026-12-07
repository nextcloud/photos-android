/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.LibraryAlbumService
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * Quick share (SH-4) against a real Nextcloud with Photos from scripts/test-server.sh; skipped unless
 * -Pphotos.testServer=<url> is given: an album with the own photos and a public link that opens without an account, a
 * free name for the second one, a shared file left out, and nothing left behind when a photo can't be copied.
 */
@RunWith(AndroidJUnit4::class)
class QuickShareServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val title = "Shared on ${System.nanoTime()}"
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val databases = LibraryDatabases(context, storage)
    private val http = OkHttpClient()
    private lateinit var service: LibraryAlbumService
    private lateinit var admin: ClientCredentials
    private lateinit var account: Account
    private lateinit var albums: AlbumRepository
    private lateinit var quickShare: QuickShareRepository

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        service = LibraryAlbumService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, USER, USER, PASSWORD)
        val accounts = FakeAccountRepository()
        account = runBlocking { accounts.add(NewAccount.Own(serverUrl, USER, USER, OwnCredentials(USER, PASSWORD))) }
        val credentials = AccountCredentialsProvider(accounts)
        val clock = Clock.systemUTC()
        albums = AlbumRepository(
            databases,
            credentials,
            service,
            { },
            clock,
            AlbumCoverStore(storage, databases, credentials, FakeSharedFileService(), clock),
        )
        quickShare = QuickShareRepository(databases, credentials, service, albums, clock)
    }

    @After
    fun tearDown() = runBlocking {
        if (serverUrl == null) return@runBlocking
        listOf(title, "$title (2)").forEach { runCatching { service.delete(admin, it) } }
        storage.cleanUp(account.id)
    }

    @Test
    fun makesAnAlbumWithALinkThatOpensWithoutAnAccount() = runTest {
        val frog = index("/Photos/Frog.jpg")
        val toucan = index("/Photos/Toucan.jpg")
        // A file shared with the user: left out.
        databases.get(account.id).mediaDao().upsert(
            listOf(remotePhoto(SHARED_ID, path = "/Shared/x.jpg").toEntityForTest().copy(mountType = "shared")),
        )

        val result = quickShare.share(account, listOf(frog, toucan, SHARED_ID), title)

        assertEquals(title, result.albumName)
        assertEquals(2, result.added)
        assertEquals(1, result.notOwn)
        assertEquals(LINK_TOKEN_LENGTH, result.token.length)
        assertEquals(setOf(frog, toucan), service.items(admin, title).map { it.fileId }.toSet())
        assertEquals(
            result.token,
            service.album(admin, title).collaborators.single { it.type == AlbumCollaborator.Type.LINK }.id,
        )
        // Anyone can read it (photos-server-api.md §7.3), and the page people open is there.
        assertEquals(MULTI_STATUS, publicPropfind(result.token))
        assertEquals(OK, get("$serverUrl/index.php/apps/photos/public/${result.token}"))
        // It is an own album here, with the link.
        assertEquals(result.token, albums.sharing(account.id, result.albumId).first()?.linkToken)

        // The same name again: " (2)".
        assertEquals("$title (2)", quickShare.share(account, listOf(frog), title).albumName)
    }

    @Test
    fun aPhotoThatCantBeCopiedLeavesNoAlbumBehind() = runTest {
        val frog = index("/Photos/Frog.jpg")
        databases.get(account.id).mediaDao().upsert(
            listOf(remotePhoto(MISSING_ID, path = "/Photos/missing-${System.nanoTime()}.jpg").toEntityForTest()),
        )

        assertThrows(NetworkException::class.java) {
            runBlocking { quickShare.share(account, listOf(frog, MISSING_ID), title) }
        }

        val gone = assertThrows(NetworkException::class.java) { runBlocking { service.album(admin, title) } }
        assertEquals(NOT_FOUND, gone.httpStatus)
        assertTrue(albums.albums(account.id).first().none { it.name == title })
    }

    /** Puts [path] into the index as the library sync would; returns its file id. */
    private suspend fun index(path: String): Long {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            """<d:prop><oc:fileid/></d:prop></d:propfind>"""
        val request = Request.Builder()
            .url("$serverUrl/remote.php/dav/files/$USER$path")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "0")
            .method("PROPFIND", body.toRequestBody("application/xml".toMediaType()))
            .build()
        val xml = http.newCall(request).execute().use { it.body.string() }
        val fileId = Regex("<oc:fileid>(\\d+)</oc:fileid>").find(xml)!!.groupValues[1].toLong()
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(fileId, path = path).toEntityForTest()))
        return fileId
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
        const val USER = "admin"
        const val PASSWORD = "admin"
        const val SHARED_ID = 9_000_001L
        const val MISSING_ID = 9_000_002L
        const val LINK_TOKEN_LENGTH = 32
        const val OK = 200
        const val MULTI_STATUS = 207
        const val NOT_FOUND = 404
    }
}
