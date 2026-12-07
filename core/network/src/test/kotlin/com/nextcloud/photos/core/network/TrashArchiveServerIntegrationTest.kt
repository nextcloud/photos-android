/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.LibraryPhotoIndexService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

/**
 * Recently deleted (SPEC §7.14) and the archive (§7.13) against a real Nextcloud from scripts/test-server.sh; skipped
 * unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class TrashArchiveServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val folder = "/Photos/TrashTest${System.nanoTime()}"
    private val http = OkHttpClient()
    private lateinit var trash: LibraryTrashService
    private lateinit var files: LibraryFileOperations
    private lateinit var index: LibraryPhotoIndexService
    private lateinit var credentials: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        trash = LibraryTrashService(clients, CertificateTrust(context))
        files = LibraryFileOperations(clients, CertificateTrust(context))
        index = LibraryPhotoIndexService(clients, CertificateTrust(context))
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        dav("MKCOL", folder)
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        dav("DELETE", folder)
        dav("DELETE", ArchivePaths.archived(folder))
    }

    @Test
    fun deletedPhotosAreListedAndCanBeRestoredOrDeletedForGood() = runTest {
        val types = setOf("image/jpeg", "image/png")
        upload("$folder/restore me.jpg")
        upload("$folder/delete me.jpg")
        upload("$folder/notes.txt", "text/plain")
        listOf("restore me.jpg", "delete me.jpg", "notes.txt").forEach {
            files.delete(credentials, "$folder/$it", null)
        }

        val mine = trash.list(credentials, types).filter { it.originalFolder == folder.trimStart('/') }
        assertEquals(setOf("restore me.jpg", "delete me.jpg"), mine.map { it.originalName }.toSet())
        assertTrue(mine.all { it.mimeType == "image/jpeg" && it.deletedAt != null && it.size > 0 })
        assertTrue(mine.zipWithNext().all { (a, b) -> (a.deletedAt ?: 0) >= (b.deletedAt ?: 0) })

        // The trash bin's own previews.
        assertEquals(HTTP_OK, get(trashPreviewPath(mine.first().fileId, PREVIEW_SIZE)))

        val restore = mine.single { it.originalName == "restore me.jpg" }
        trash.restore(credentials, restore.trashName)
        assertEquals(HTTP_OK, get("/remote.php/dav/files/admin$folder/restore%20me.jpg"))

        val delete = mine.single { it.originalName == "delete me.jpg" }
        trash.deletePermanently(credentials, delete.trashName)
        val left = trash.list(credentials, types + "text/plain").filter { it.originalFolder == folder.trimStart('/') }
        assertEquals(listOf("notes.txt"), left.map { it.originalName })
        assertEquals(404, statusOf { trash.restore(credentials, delete.trashName) })

        trash.empty(credentials)
        assertTrue(trash.list(credentials, types + "text/plain").isEmpty())
    }

    @Test
    fun archiveMovesBelowTheArchiveFolderAndBack() = runTest {
        val path = "$folder/2026/archive me.jpg"
        dav("MKCOL", "$folder/2026")
        upload(path)
        val archived = ArchivePaths.archived(path)

        // The archive's parent folders do not exist yet: they are created.
        files.move(credentials, path, archived)
        assertEquals(HTTP_NOT_FOUND, get("/remote.php/dav/files/admin$folder/2026/archive%20me.jpg"))
        assertEquals(HTTP_OK, get("/remote.php/dav/files/admin/.archive$folder/2026/archive%20me.jpg"))

        // The archive is listed like a timeline folder; the timeline folder no longer has the photo.
        val mimes = PhotosConfig().let { it.imageMimes + it.videoMimes }
        val inArchive = index.page(credentials, ArchivePaths.ROOT, mimes, IndexQuery.All, null, PAGE).items
        assertTrue(inArchive.any { it.path == archived })
        val inFolder = index.page(credentials, folder, mimes, IndexQuery.All, null, PAGE).items
        assertFalse(inFolder.any { it.name == "archive me.jpg" })

        // Not over another file.
        upload(path)
        assertEquals(412, statusOf { files.move(credentials, archived, path) })
        dav("DELETE", path)

        files.move(credentials, archived, ArchivePaths.original(archived))
        assertEquals(HTTP_OK, get("/remote.php/dav/files/admin$folder/2026/archive%20me.jpg"))
        assertEquals(HTTP_NOT_FOUND, get("/remote.php/dav/files/admin/.archive$folder/2026/archive%20me.jpg"))
    }

    private fun upload(path: String, type: String = "image/jpeg") {
        val body = if (type ==
            "image/jpeg"
        ) {
            Base64.getDecoder().decode(TINY_JPEG).toRequestBody()
        } else {
            "notes".toRequestBody()
        }
        val request = Request.Builder().url(davUrl(path)).put(body).header("Content-Type", type).auth().build()
        http.newCall(request).execute().use { assertTrue(it.code in 200..299) }
    }

    private fun dav(method: String, path: String) {
        val request = Request.Builder().url(davUrl(path)).method(method, null).auth().build()
        http.newCall(request).execute().close()
    }

    private fun get(path: String): Int =
        http.newCall(Request.Builder().url(serverUrl + path).auth().build()).execute().use { it.code }

    private fun davUrl(path: String) = "$serverUrl/remote.php/dav/files/admin" + path.replace(" ", "%20")

    private fun Request.Builder.auth() = header("Authorization", Credentials.basic("admin", "admin"))

    private fun statusOf(block: suspend () -> Unit): Int? =
        assertThrows(NetworkException::class.java) { runBlocking { block() } }.httpStatus

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_NOT_FOUND = 404
        const val PREVIEW_SIZE = 256
        const val PAGE = 100

        /** A 16 × 16 JPEG, so the server can make previews. */
        const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
