/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.upload

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * Manual upload against a real Nextcloud (SPEC §7.17), from scripts/test-server.sh; skipped unless
 * -Pphotos.testServer=<url> is given. Small PUT, chunked upload of a file above 10 MB, resume after a cut-off chunk,
 * and names that are taken.
 */
@RunWith(AndroidJUnit4::class)
class UploadServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val folder = "/upload-test-${System.currentTimeMillis()}"
    private lateinit var service: LibraryUploadService
    private lateinit var credentials: ClientCredentials
    private val http = OkHttpClient()

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryUploadService(NextcloudClientFactory(context, SsoAccounts(context)))
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
    }

    @After
    fun tearDown() {
        if (serverUrl != null) dav("DELETE", folder)
    }

    @Test
    fun smallFileInOneRequestWithCaptureTime() = runTest {
        val data = Random.nextBytes(SMALL)
        service.createFolder(credentials, folder)

        val file = service.put(credentials, "$folder/IMG 1.jpg", content(data), MODIFIED, MODIFIED) {}

        assertNotNull(file.fileId)
        assertArrayEquals(data, download("$folder/IMG 1.jpg"))
        assertEquals(MODIFIED, lastModified("$folder/IMG 1.jpg"))
    }

    @Test
    fun putNeverOverwritesAndCreatesFolders() = runTest {
        service.put(credentials, "$folder/a/b/x.jpg", content(byteArrayOf(1)), null, null) {}

        val taken = assertThrows(NetworkException::class.java) {
            runBlocking { service.put(credentials, "$folder/a/b/x.jpg", content(byteArrayOf(2)), null, null) {} }
        }

        assertEquals(PRECONDITION_FAILED, taken.httpStatus)
        assertArrayEquals(byteArrayOf(1), download("$folder/a/b/x.jpg"))
    }

    @Test
    fun chunkedUploadOfALargeFile() = runTest {
        val data = Random.nextBytes((ChunkPlan.CHUNKED_ABOVE + EXTRA).toInt())
        val chunkSize = ChunkPlan.chunkSize(data.size.toLong())
        val id = "photos-test-${System.nanoTime()}"
        val path = "$folder/VID 1.mp4"
        service.createFolder(credentials, folder)
        service.startChunked(credentials, id, path)
        var sent = 0L

        ChunkPlan.chunks(data.size.toLong(), chunkSize).forEach { chunk ->
            service.putChunk(credentials, id, chunk.number, content(data), chunk.offset, chunk.length, path) {
                sent = chunk.offset + it
            }
        }
        val file = service.assemble(credentials, id, path, data.size.toLong(), MODIFIED)

        assertEquals(data.size.toLong(), sent)
        assertNotNull(file.fileId)
        assertArrayEquals(data, download(path))
        assertEquals(MODIFIED, lastModified(path))
    }

    @Test
    fun resumesAfterACutOffChunk() = runTest {
        val data = Random.nextBytes((ChunkPlan.CHUNK_SIZE * 2 + EXTRA).toInt())
        val chunkSize = ChunkPlan.CHUNK_SIZE
        val chunks = ChunkPlan.chunks(data.size.toLong(), chunkSize)
        val id = "photos-test-${System.nanoTime()}"
        val path = "$folder/VID 2.mp4"
        service.createFolder(credentials, folder)
        service.startChunked(credentials, id, path)
        chunks[0].let { service.putChunk(credentials, id, it.number, content(data), it.offset, it.length, path) {} }
        // The connection breaks in chunk 2: the server keeps a part of it.
        val partial = chunks[1].copy(length = chunks[1].length / 2)
        service.putChunk(credentials, id, partial.number, content(data), partial.offset, partial.length, path) {}

        val uploaded = service.uploadedChunks(credentials, id)!!
        val remaining = ChunkPlan.remaining(data.size.toLong(), chunkSize, uploaded)
        assertEquals(listOf(2, 3), remaining.map { it.number })
        remaining.forEach { service.putChunk(credentials, id, it.number, content(data), it.offset, it.length, path) {} }
        service.assemble(credentials, id, path, data.size.toLong(), MODIFIED)

        assertArrayEquals(data, download(path))
        assertNull(service.uploadedChunks(credentials, id))
    }

    @Test
    fun takenNameKeepsTheChunksForTheNextName() = runTest {
        val data = Random.nextBytes((ChunkPlan.MIN_CHUNK_SIZE + EXTRA).toInt())
        val id = "photos-test-${System.nanoTime()}"
        service.put(credentials, "$folder/VID 3.mp4", content(byteArrayOf(1)), null, null) {}
        service.startChunked(credentials, id, "$folder/VID 3.mp4")
        service.putChunk(credentials, id, 1, content(data), 0, data.size.toLong(), "$folder/VID 3.mp4") {}

        val taken = assertThrows(NetworkException::class.java) {
            runBlocking { service.assemble(credentials, id, "$folder/VID 3.mp4", data.size.toLong(), null) }
        }
        assertEquals(PRECONDITION_FAILED, taken.httpStatus)
        service.assemble(credentials, id, "$folder/VID 3 (2).mp4", data.size.toLong(), null)

        assertArrayEquals(data, download("$folder/VID 3 (2).mp4"))
        assertArrayEquals(byteArrayOf(1), download("$folder/VID 3.mp4"))
    }

    @Test
    fun cancelRemovesTheChunks() = runTest {
        val id = "photos-test-${System.nanoTime()}"
        service.createFolder(credentials, folder)
        service.startChunked(credentials, id, "$folder/x.mp4")
        service.putChunk(credentials, id, 1, content(byteArrayOf(1, 2, 3)), 0, 3, "$folder/x.mp4") {}

        service.cancelChunked(credentials, id)

        assertNull(service.uploadedChunks(credentials, id))
    }

    private fun content(data: ByteArray) = object : UploadContent {
        override val length: Long = data.size.toLong()

        override fun open(offset: Long): InputStream =
            ByteArrayInputStream(data, offset.toInt(), data.size - offset.toInt())
    }

    private fun url(path: String) = "$serverUrl/remote.php/dav/files/admin" +
        path.split('/').joinToString("/") { android.net.Uri.encode(it) }

    private fun dav(method: String, path: String): okhttp3.Response = http.newCall(
        Request.Builder().url(url(path)).method(method, null).header("Authorization", AUTH).build(),
    ).execute().also { it.close() }

    private fun download(path: String): ByteArray = http.newCall(
        Request.Builder().url(url(path)).header("Authorization", AUTH).build(),
    ).execute().use { it.body.bytes() }

    private fun lastModified(path: String): Long = http.newCall(
        Request.Builder().url(url(path)).head().header("Authorization", AUTH).build(),
    ).execute().use { response ->
        Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(response.header("Last-Modified"))).epochSecond
    }

    private companion object {
        val AUTH = Credentials.basic("admin", "admin")
        const val SMALL = 2048
        const val EXTRA = 1234L
        const val MODIFIED = 1_600_000_000L
        const val PRECONDITION_FAILED = 412
    }
}
