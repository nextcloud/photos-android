/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.PhotosConfigService
import com.nextcloud.photos.core.network.backup.LibraryBackupLookupService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.network.upload.LibraryUploadService
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import com.nextcloud.photos.core.testing.FakeMediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Backup runs (SPEC §7.18.5) against a real Nextcloud (scripts/test-server.sh; skipped unless
 * -Pphotos.testServer=<url> is given): a whole run from the MediaStore pass to `UPLOADED` with what the Files app
 * uploaded before matched, `X-OC-MTime` and `X-OC-CTime` stored as the Files app's conflict check reads them, a chunked
 * upload that resumes after the run was interrupted, and a destination taken by another file.
 */
@RunWith(AndroidJUnit4::class)
class BackupRunServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "Run${System.currentTimeMillis()}"
    private val deviceFolder = "DCIM/$name/"
    private val filesFolder = "/InstantUpload/$name"
    private val http = OkHttpClient.Builder().readTimeout(2, TimeUnit.MINUTES).build()
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness
    private lateinit var uploads: InterruptibleUploads

    @get:Rule
    val files = TemporaryFolder()

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        val certificates = CertificateTrust(context)
        uploads = InterruptibleUploads(LibraryUploadService(clients))
        backup = BackupHarness(
            lookup = LibraryBackupLookupService(clients, certificates),
            filesApp = { credentials ->
                ServerFilesAutoUploadDetector(
                    SsoAccounts(context),
                    credentials,
                    PhotosConfigService(clients, certificates),
                )
            },
            serverUrl = serverUrl!!,
            user = USER,
            password = PASSWORD,
            uploads = uploads,
        )
        // Files' default: /InstantUpload/<folder>, original names, no date folders.
        backup.settings {
            BackupSettings(wanted = true, setUp = true)
                .withFolder(BackupFolder(relativePath = deviceFolder, name = name, enabled = true))
        }
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        dav("DELETE", filesFolder)
        backup.cleanUp()
    }

    @Test
    fun aRunUploadsWithTheFilesAppsTimesAndSkipsWhatFilesUploaded() {
        val photos = (1..3).map { photo("IMG_$it.jpg", TIME + it * MINUTE) }
        // The Files app's auto upload had the first one.
        dav("MKCOL", "/InstantUpload")
        dav("MKCOL", filesFolder)
        put("$filesFolder/${photos[0].name}", photos[0].bytes, photos[0].modified)

        val result = backup.run()

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 2, failed = 0), result)
        assertEquals(BackupMatch.FILES_APP, backup.row(photos[0].id).matchedBy)
        for (photo in photos.drop(1)) {
            val row = backup.row(photo.id)
            assertEquals(BackupState.UPLOADED, row.state)
            assertEquals("$filesFolder/${photo.name}", row.remotePath)
            assertNotNull(row.remoteFileId)
            assertArrayEquals(photo.bytes, get(row.remotePath!!))
            // What the Files app's RemoteFile.isSame compares with the device file: size, modification time and
            // creation time, the latter two as the Files app reads them (File.lastModified, BasicFileAttributes).
            val stored = times(row.remotePath!!)
            assertEquals(photo.file.lastModified() / MILLIS, stored.modified)
            assertEquals(creationTime(photo.file), stored.created)
            assertEquals(photo.bytes.size.toLong(), stored.size)
        }
        // Nothing twice: another run uploads nothing.
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 0, failed = 0), backup.run(manual = true))
        assertEquals(3, list(filesFolder).size)
    }

    @Test
    fun aChunkedUploadResumesAfterTheRunWasInterrupted() = runBlocking {
        val video = photo("VID_1.mp4", TIME, size = (ChunkPlan.CHUNK_SIZE * 2 + CHUNK_REST).toInt(), video = true)
        uploads.holdChunk = 2
        val run = async(Dispatchers.IO) { backup.runner.run(backup.account, manual = false) }
        uploads.holding.await()
        run.cancel()
        runCatching { run.await() }
        val waiting = backup.row(video.id)
        assertEquals(BackupState.QUEUED, waiting.state)
        assertNotNull(waiting.chunkUploadId)
        assertEquals(listOf(1), uploads.chunks)

        uploads.holdChunk = null
        uploads.chunks.clear()
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 1, failed = 0), backup.run())

        assertEquals("only the chunks the server did not have", listOf(2, 3), uploads.chunks)
        assertArrayEquals(video.bytes, get("$filesFolder/VID_1.mp4"))
        val stored = times("$filesFolder/VID_1.mp4")
        assertEquals(video.file.lastModified() / MILLIS, stored.modified)
        assertEquals(creationTime(video.file), stored.created)
        assertEquals(BackupState.UPLOADED, backup.row(video.id).state)
    }

    @Test
    fun aNameTakenByAnotherFileGetsTheFilesAppsCopyName() {
        val photo = photo("IMG_1.jpg", TIME)
        dav("MKCOL", "/InstantUpload")
        dav("MKCOL", filesFolder)
        put("$filesFolder/IMG_1.jpg", Random.nextBytes(OTHER_SIZE), OLDER)

        backup.run()

        assertEquals("$filesFolder/IMG_1 (2).jpg", backup.row(photo.id).remotePath)
        assertArrayEquals(photo.bytes, get("$filesFolder/IMG_1 (2).jpg"))
        assertEquals(OTHER_SIZE, get("$filesFolder/IMG_1.jpg").size)
    }

    /** Uploads to the server, and holds [holdChunk] until the run is cancelled; records the chunks sent. */
    private class InterruptibleUploads(private val service: UploadService) : UploadService by service {
        var holdChunk: Int? = null
        val holding = CompletableDeferred<Unit>()
        val chunks = mutableListOf<Int>()

        override suspend fun putChunk(
            credentials: ClientCredentials,
            uploadId: String,
            number: Int,
            content: UploadContent,
            offset: Long,
            length: Long,
            remotePath: String,
            onProgress: (Long) -> Unit,
        ) {
            if (number == holdChunk) {
                holding.complete(Unit)
                awaitCancellation()
            }
            service.putChunk(credentials, uploadId, number, content, offset, length, remotePath, onProgress)
            chunks += number
        }
    }

    private class Photo(val id: Long, val name: String, val bytes: ByteArray, val modified: Long, val file: File)

    /** A photo in MediaStore, with its file on "disk" so the upload reads its times as the Files app does. */
    private fun photo(fileName: String, modified: Long, size: Int = PHOTO_SIZE, video: Boolean = false): Photo {
        val bytes = Random.nextBytes(size)
        val file = files.newFile(fileName).apply {
            writeBytes(bytes)
            setLastModified(modified * MILLIS)
        }
        val id = media.insert(
            deviceFolder,
            fileName,
            video = video,
            bytes = bytes,
            dateModified = modified,
            dateTaken = modified * MILLIS,
            data = file.absolutePath,
        )
        return Photo(id, fileName, bytes, modified, file)
    }

    private fun creationTime(file: File) =
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime().to(TimeUnit.SECONDS)

    private data class Stored(val size: Long, val modified: Long, val created: Long)

    /** `getlastmodified` and `nc:creation_time`, as the Files app's `ReadFileRemoteOperation` reads them. */
    private fun times(path: String): Stored {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns"><d:prop>
            <d:getlastmodified/><d:getcontentlength/><nc:creation_time/></d:prop></d:propfind>"""
        val xml = http.newCall(
            request(path).method("PROPFIND", body.toRequestBody(XML)).header("Depth", "0").build(),
        ).execute().use { it.body.string() }
        val modified = Regex("<d:getlastmodified>([^<]+)<").find(xml)!!.groupValues[1]
        val size = Regex("<d:getcontentlength>([^<]+)<").find(xml)!!.groupValues[1]
        val created = Regex("<nc:creation_time>([^<]+)<").find(xml)!!.groupValues[1]
        return Stored(
            size = size.toLong(),
            modified = java.time.ZonedDateTime.parse(modified, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toEpochSecond(),
            created = created.toLong(),
        )
    }

    private fun list(folder: String): List<String> {
        val xml = http.newCall(request(folder).method("PROPFIND", null).header("Depth", "1").build())
            .execute().use { it.body.string() }
        return Regex("<d:href>([^<]+)</d:href>").findAll(xml).map { it.groupValues[1] }
            .filterNot { it.endsWith("/") }.toList()
    }

    private fun put(path: String, bytes: ByteArray, modified: Long) {
        val request = request(path).put(bytes.toRequestBody()).header("X-OC-MTime", modified.toString()).build()
        http.newCall(request).execute().use { assertTrue("PUT $path: ${it.code}", it.isSuccessful) }
    }

    private fun get(path: String): ByteArray = http.newCall(request(path).get().build()).execute().use {
        assertTrue("GET $path: ${it.code}", it.isSuccessful)
        it.body.bytes()
    }

    private fun dav(method: String, path: String) {
        http.newCall(request(path).method(method, null).build()).execute().close()
    }

    private fun request(path: String) = Request.Builder()
        .url("$serverUrl/remote.php/dav/files/$USER" + path.split('/').joinToString("/") { Uri.encode(it) })
        .header("Authorization", Credentials.basic(USER, PASSWORD))

    private companion object {
        const val USER = "admin"
        const val PASSWORD = "admin"
        const val PHOTO_SIZE = 4096
        const val OTHER_SIZE = 1000
        const val CHUNK_REST = 4321L
        const val TIME = 1_714_566_645L
        const val OLDER = 1_600_000_000L
        const val MINUTE = 60L
        const val MILLIS = 1000L
        val XML = "application/xml".toMediaType()
    }
}
