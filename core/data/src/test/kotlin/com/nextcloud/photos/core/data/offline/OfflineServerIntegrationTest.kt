/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.network.AuthenticatedHttpClients
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeOfflineScheduler
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * Available offline against a real Nextcloud (SPEC §7.19), from scripts/test-server.sh; skipped unless
 * -Pphotos.testServer=<url> is given: the original is downloaded, a new version on the server (new ETag) is downloaded
 * again, and the 4096 preview is kept with "Large previews".
 */
@RunWith(AndroidJUnit4::class)
class OfflineServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val path = "/offline-test-${System.currentTimeMillis()}.jpg"
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val databases = LibraryDatabases(context, storage)
    private val settings = FakeSettingsRepository()
    private val raw = OkHttpClient()
    private lateinit var account: Account
    private lateinit var store: OfflineStore
    private lateinit var sync: OfflineSync

    @Before
    fun setUp() = runTest {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val accounts = FakeAccountRepository()
        account = accounts.add(NewAccount.Own(serverUrl!!, USER, USER, OwnCredentials(USER, PASSWORD)))
        val http = AccountHttp(
            AccountCredentialsProvider(accounts),
            AuthenticatedHttpClients(NextcloudClientFactory(context, SsoAccounts(context))),
        )
        store = OfflineStore(databases, storage, FakeOfflineScheduler(), Clock.systemUTC())
        sync = OfflineSync(databases, store, HttpOfflineDownloader(http), settings) { _, _ -> true }
    }

    @After
    fun tearDown() = runTest {
        if (serverUrl == null) return@runTest
        dav("DELETE", path).close()
        storage.cleanUp(account.id)
    }

    @Test
    fun downloadsTheOriginalAndAgainWhenItChangesOnTheServer() = runTest {
        val first = fixture()
        val fileId = upload(first)
        index(fileId)
        store.pin(account.id, listOf(fileId))

        assertEquals(OfflineOutcome.DONE, sync.run(account))
        val copy = store.copy(account.id, fileId)!!
        assertArrayEquals(first, copy.file.readBytes())

        // A new version of the file: new ETag on the server, seen by the next library sync.
        val second = first + byteArrayOf(0, 1, 2, 3)
        upload(second)
        index(fileId)
        assertNotEquals(copy.etag, databases.get(account.id).mediaDao().get(fileId)!!.etag)
        assertEquals(OfflineOutcome.DONE, sync.run(account))

        val updated = store.copy(account.id, fileId)!!
        assertArrayEquals(second, updated.file.readBytes())
        assertEquals(databases.get(account.id).mediaDao().get(fileId)!!.etag, updated.etag)
        assertTrue("the old version is gone", !copy.file.exists())
    }

    @Test
    fun keepsTheLargePreviewWhenAskedTo() = runTest {
        val fileId = upload(fixture())
        index(fileId)
        settings.setOfflineQuality(OfflineQuality.LARGE_PREVIEWS)
        store.pin(account.id, listOf(fileId))

        assertEquals(OfflineOutcome.DONE, sync.run(account))

        val copy = store.copy(account.id, fileId)!!
        assertEquals(OfflineQuality.LARGE_PREVIEWS, copy.quality)
        val bytes = copy.file.readBytes()
        assertTrue("a JPEG preview", bytes.size > 2 && bytes[0] == JPEG_0 && bytes[1] == JPEG_1)
    }

    /** What the library sync would store: the file with its id and current ETag. */
    private suspend fun index(fileId: Long) {
        val (_, etag) = properties()
        databases.get(account.id).mediaDao().upsert(
            listOf(remotePhoto(fileId, path = path).toEntityForTest().copy(etag = etag)),
        )
        assertEquals(fileId, properties().first)
    }

    private fun upload(bytes: ByteArray): Long {
        dav("PUT", path, bytes.toRequestBody("image/jpeg".toMediaType())).use { check(it.isSuccessful) { it.code } }
        return properties().first
    }

    /** File id and ETag as the server reports them. */
    private fun properties(): Pair<Long, String> {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            """<d:prop><oc:fileid/><d:getetag/></d:prop></d:propfind>"""
        val xml = dav("PROPFIND", path, body.toRequestBody("application/xml".toMediaType()), depth = "0")
            .use { it.body.string() }
        val fileId = Regex("<oc:fileid>(\\d+)</oc:fileid>").find(xml)!!.groupValues[1].toLong()
        val etag = Regex("<d:getetag>&quot;([^&<]+)&quot;</d:getetag>|<d:getetag>\"?([^\"<]+)\"?</d:getetag>")
            .find(xml)!!.groupValues.drop(1).first { it.isNotEmpty() }
        return fileId to etag
    }

    private fun dav(method: String, path: String, body: okhttp3.RequestBody? = null, depth: String? = null) =
        raw.newCall(
            Request.Builder()
                .url("$serverUrl/remote.php/dav/files/$USER$path")
                .header("Authorization", Credentials.basic(USER, PASSWORD))
                .apply { depth?.let { header("Depth", it) } }
                .method(method, body)
                .build(),
        ).execute()

    private fun fixture() =
        requireNotNull(javaClass.getResourceAsStream("/fixtures/media/motion_photo.jpg")).readBytes()

    private companion object {
        const val USER = "admin"
        const val PASSWORD = "admin"
        const val JPEG_0 = 0xFF.toByte()
        const val JPEG_1 = 0xD8.toByte()
    }
}
