/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.exif.ExifParser
import com.nextcloud.photos.core.domain.media.ByteSource
import com.nextcloud.photos.core.domain.media.MotionPhotos
import com.nextcloud.photos.core.domain.media.VideoDuration
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.MotionVideo
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.ServerVersion
import com.nextcloud.photos.core.network.features.FeatureService
import com.nextcloud.photos.core.network.index.IndexCursor
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.LibraryPhotoIndexService
import com.nextcloud.photos.core.network.media.HttpByteSource
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Runs against a real Nextcloud from scripts/test-server.sh; skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class ServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private lateinit var accountService: AccountService
    private lateinit var loginFlowService: LoginFlowService

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        accountService =
            AccountService(context, NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        loginFlowService = LoginFlowService(context, CertificateTrust(context))
    }

    @Test
    fun serverIsSupportedNextcloud() = runTest {
        assertTrue(accountService.serverVersion(serverUrl!!) >= ServerVersion.MINIMUM)
    }

    @Test
    fun validCredentialsReturnUser() = runTest {
        val user = accountService.currentUser(credentials("admin", "admin"))
        assertEquals("admin", user.userId)
    }

    @Test
    fun wrongPasswordIsUnauthorized() {
        val exception = assertThrows(NetworkException::class.java) {
            runBlocking { accountService.currentUser(credentials("admin", "wrong")) }
        }
        assertEquals(NetworkFailure.UNAUTHORIZED, exception.failure)
    }

    @Test
    fun loginFlowStartsAndIsPending() = runTest {
        val session = loginFlowService.start(serverUrl!!)
        assertTrue(session.loginUrl.contains("/login/v2/flow"))
        assertNull(loginFlowService.poll(session))
    }

    @Test
    fun detectsFeaturesOfStockServer() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val features = FeatureService(
            NextcloudClientFactory(context, SsoAccounts(context)),
            CertificateTrust(context),
        ).detect(credentials("admin", "admin"))
        assertTrue(features.version!! >= ServerVersion.MINIMUM)
        assertTrue(features.photosDav)
        assertTrue(features.systemTags)
        assertTrue(features.trashbin)
        assertEquals(listOf("/Photos"), features.photos.sourceFolders)
        assertEquals(ServerFeatures.ConfigSource.INITIAL_STATE, features.configSource)
    }

    @Test
    fun noRemoteWipeForNormalLogin() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(
            RemoteWipeService(
                NextcloudClientFactory(context, SsoAccounts(context)),
            ).isWipeRequested(credentials("admin", "admin")),
        )
    }

    @Test
    fun indexesThePhotosFolderInPages() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val service =
            LibraryPhotoIndexService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        val credentials = credentials("admin", "admin")
        assertTrue(service.folderEtag(credentials, "/Photos")!!.isNotEmpty())
        assertNull(service.folderEtag(credentials, "/does-not-exist"))

        val mimes = PhotosConfig.DEFAULT_IMAGE_MIMES + PhotosConfig.DEFAULT_VIDEO_MIMES
        val all = service.page(credentials, "/Photos", mimes, IndexQuery.All, null, 1000).items
        assertTrue(all.isNotEmpty())
        assertTrue(all.all { it.path.startsWith("/Photos/") && it.etag.isNotEmpty() })

        // Small pages return every item exactly once.
        val paged = mutableListOf<Long>()
        var cursor: IndexCursor? = null
        do {
            val page = service.page(credentials, "/Photos", mimes, IndexQuery.All, cursor, 2)
            paged += page.items.map { it.fileId }
            cursor = page.next
        } while (cursor != null)
        assertEquals(all.map { it.fileId }.sorted(), paged.sorted())
        assertEquals(paged.size, paged.toSet().size)
    }

    @Test
    fun timelineFoldersCanBeListedAndWritten() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        val service = PhotosConfigService(clients, CertificateTrust(context))
        val credentials = credentials("admin", "admin")
        assertTrue("/Photos" in service.listFolders(credentials, "/"))
        // Writing the default keeps the test server as it was.
        service.setSourceFolders(credentials, listOf("/Photos"))
    }

    @Test
    fun exifOfAPhotoIsRead() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val service =
            PhotoMetadataService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        val tags = service.exifTags(credentials("admin", "admin"), "/Photos/Frog.jpg")
        assertEquals("Canon EOS 5D Mark III", tags["Model"])
        assertEquals("28/5", tags["FNumber"])
    }

    /**
     * TL-2: the capture offset of a photo taken at 23:30 in Tokyo (EXIF `OffsetTimeOriginal` +09:00) is read in a
     * SEARCH by file id, and gives the real capture time and the Tokyo date whatever the server made of the wall-clock
     * time (Nextcloud 33 reads it as UTC, Photos 7 applies the offset).
     */
    @Test
    fun captureOffsetsAreReadInOneSearch() = runTest {
        val credentials = credentials("admin", "admin")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val factory = NextcloudClientFactory(context, SsoAccounts(context))
        val client = AuthenticatedHttpClients(factory).client(credentials)
        val folder = "$serverUrl/remote.php/dav/files/admin/photos-android-offsets"
        try {
            client.newCall(okhttp3.Request.Builder().url(folder).method("MKCOL", null).build()).execute().close()
            val bytes = requireNotNull(javaClass.getResourceAsStream("/media/exif_tokyo.jpg")).readBytes()
            val put = okhttp3.Request.Builder().url("$folder/tokyo.jpg").put(bytes.toRequestBody()).build()
            client.newCall(put).execute().use { assertTrue("PUT: ${it.code}", it.isSuccessful) }
            val index = LibraryPhotoIndexService(factory, CertificateTrust(context))
            val photo = index.page(
                credentials,
                "/photos-android-offsets",
                PhotosConfig.DEFAULT_IMAGE_MIMES,
                IndexQuery.All,
                null,
                10,
            ).items.single()
            val frog = index.page(credentials, "/Photos", PhotosConfig.DEFAULT_IMAGE_MIMES, IndexQuery.All, null, 100)
                .items.first { it.name == "Frog.jpg" }

            val files = PhotoMetadataService(factory, CertificateTrust(context))
                .exifOfFiles(credentials, listOf(photo.fileId, frog.fileId, Long.MAX_VALUE / 2))
                .associateBy { it.fileId }
            assertEquals(setOf(photo.fileId, frog.fileId), files.keys)
            assertEquals(photo.etag, files.getValue(photo.fileId).etag)
            val exif = ExifParser.parse(files.getValue(photo.fileId).tags)
            assertEquals("+09:00", exif.offset)
            val capture = CaptureTime.resolve(
                photo.originalDateTime!!,
                exif.localTime,
                ExifParser.parseOffset(exif.offset),
                ZoneId.of("Europe/Berlin"),
            )
            assertEquals(OffsetDateTime.parse("2024-06-14T23:30:00+09:00").toEpochSecond(), capture.instant)
            assertEquals(
                LocalDate.of(2024, 6, 14),
                CaptureTime.localDate(capture.instant, capture.offset, ZoneOffset.UTC),
            )
            // The skeleton's photos have no offset.
            assertNull(ExifParser.parse(files.getValue(frog.fileId).tags).offset)
        } finally {
            client.newCall(okhttp3.Request.Builder().url(folder).delete().build()).execute().close()
        }
    }

    /**
     * Video durations and motion photos are read from the files with range requests (SPEC §5.4, §6.4); Nextcloud 33
     * answers them with 206. The stock server has no video in /Photos, so the test uploads its own.
     */
    @Test
    fun videoAndMotionPhotoHeadersAreReadWithRangeRequests() = runTest {
        val credentials = credentials("admin", "admin")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val client = AuthenticatedHttpClients(NextcloudClientFactory(context, SsoAccounts(context))).client(credentials)
        val folder = "$serverUrl/remote.php/dav/files/admin/photos-android-ranges"
        try {
            client.newCall(okhttp3.Request.Builder().url(folder).method("MKCOL", null).build()).execute().close()
            val sources = listOf("video_moov_end.mp4", "motion_photo.jpg").associateWith { name ->
                val bytes = requireNotNull(javaClass.getResourceAsStream("/media/$name")).readBytes()
                val put = okhttp3.Request.Builder().url("$folder/$name").put(bytes.toRequestBody()).build()
                client.newCall(put).execute().use { assertTrue("PUT $name: ${it.code}", it.isSuccessful) }
                HttpByteSource(client, "$folder/$name", bytes.size.toLong(), blockSize = RANGE_BLOCK)
            }
            assertEquals(VIDEO_MS, VideoDuration.read(sources.getValue("video_moov_end.mp4")))
            val photo = sources.getValue("motion_photo.jpg")
            assertEquals(MotionVideo(photo.size - VIDEO_BYTES, VIDEO_BYTES), MotionPhotos.find(photo))
            // The video's own header, read from the server through the photo's offset
            val video = MotionPhotos.find(photo)!!
            val embedded = HttpByteSource(client, "$folder/motion_photo.jpg", photo.size, blockSize = RANGE_BLOCK)
            assertEquals(VIDEO_MS, VideoDuration.read(OffsetSource(embedded, video.offset, video.length)))
        } finally {
            client.newCall(okhttp3.Request.Builder().url(folder).delete().build()).execute().close()
        }
    }

    private class OffsetSource(private val source: ByteSource, private val offset: Long, override val size: Long) :
        ByteSource {
        override suspend fun read(position: Long, length: Int) =
            source.read(offset + position, minOf(length.toLong(), size - position).toInt())
    }

    @Test
    fun unreachableServer() {
        val exception = assertThrows(NetworkException::class.java) {
            runBlocking { accountService.serverVersion("http://127.0.0.1:1") }
        }
        assertEquals(NetworkFailure.UNREACHABLE, exception.failure)
    }

    private companion object {
        const val RANGE_BLOCK = 512
        const val VIDEO_MS = 2_500L
        const val VIDEO_BYTES = 1793L
    }

    private fun credentials(login: String, password: String) =
        ClientCredentials.Basic(serverUrl = serverUrl!!, userId = login, loginName = login, appPassword = password)
}
