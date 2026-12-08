/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.tags

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

/**
 * System tags (SPEC §7.10) against a real Nextcloud from scripts/test-server.sh: create, assign, list, unassign, and
 * a read-only share that cannot be tagged. Skipped unless -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class TagServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val stamp = System.nanoTime()
    private val folder = "/Photos/TagTest$stamp"
    private val name = "Tag test $stamp"
    private val http = OkHttpClient()
    private val createdTags = mutableListOf<Long>()
    private lateinit var tags: LibraryTagService
    private lateinit var credentials: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        tags = LibraryTagService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        dav(ADMIN, "MKCOL", "/Photos")
        dav(ADMIN, "MKCOL", folder)
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        dav(ADMIN, "DELETE", folder)
        dav(BOB, "DELETE", "/TagShare$stamp")
        createdTags.forEach { send(ADMIN, "DELETE", "$serverUrl/remote.php/dav/systemtags/$it") }
    }

    @Test
    fun createAssignListAndUnassign() = runTest {
        val photo = upload(ADMIN, "$folder/beach.jpg")
        upload(ADMIN, "$folder/notes.txt", "text/plain")

        val tag = tags.create(credentials, name).also { createdTags += it.id }
        assertEquals(name, tag.name)
        // A taken name (in any case) gives the existing tag.
        assertEquals(tag.id, tags.create(credentials, name.uppercase()).id)
        val all = tags.all(credentials).single { it.id == tag.id }
        assertTrue(all.userVisible && all.userAssignable && all.canAssign)

        tags.assign(credentials, photo, tag.id)
        // Again: already there, not an error.
        tags.assign(credentials, photo, tag.id)

        val inUse = tags.inUse(credentials).single { it.id == tag.id }
        assertEquals(1, inUse.count)
        assertEquals(photo, inUse.coverFileId)
        assertEquals(listOf(tag.id), tags.tagsOf(credentials, photo).map { it.id })
        val files = tags.files(credentials, tag.id)
        assertEquals(listOf("$folder/beach.jpg"), files.map { it.path })
        assertEquals("image/jpeg", files.single().mimeType)
        assertNotEquals("", files.single().etag)
        assertEquals(setOf(photo), tags.fileIds(credentials, tag.id))

        tags.unassign(credentials, photo, tag.id)
        tags.unassign(credentials, photo, tag.id)
        assertTrue(tags.files(credentials, tag.id).isEmpty())
        assertFalse(tags.inUse(credentials).any { it.id == tag.id })
        assertEquals(HTTP_PRECONDITION_FAILED, statusOf { tags.assign(credentials, photo, Long.MAX_VALUE / 2) })
    }

    @Test
    fun aReadOnlyShareCannotBeTagged() = runTest {
        val share = "/TagShare$stamp"
        dav(BOB, "MKCOL", share)
        upload(BOB, "$share/bob.jpg")
        val body = FormBody.Builder()
            .add("path", share)
            .add("shareType", "0")
            .add("shareWith", "admin")
            .add("permissions", "1")
            .build()
        val shared = Request.Builder()
            .url("$serverUrl/ocs/v2.php/apps/files_sharing/api/v1/shares")
            .post(body)
            .header("OCS-APIRequest", "true")
            .header("Authorization", BOB.second)
            .build()
        http.newCall(shared).execute().use { assertEquals(HTTP_OK, it.code) }
        val photo = fileId(ADMIN, "$share/bob.jpg")
        val tag = tags.create(credentials, name).also { createdTags += it.id }

        assertEquals(HTTP_FORBIDDEN, statusOf { tags.assign(credentials, photo, tag.id) })
    }

    /** Uploads a small file as [user] and returns its file id. */
    private fun upload(user: Pair<String, String>, path: String, type: String = "image/jpeg"): Long {
        val body = if (type ==
            "image/jpeg"
        ) {
            Base64.getDecoder().decode(TINY_JPEG).toRequestBody()
        } else {
            "x".toRequestBody()
        }
        val request = Request.Builder().url(davUrl(user, path)).put(body).header("Content-Type", type)
            .header("Authorization", user.second).build()
        http.newCall(request).execute().use { assertTrue(it.code in HTTP_OK..HTTP_LAST_SUCCESS) }
        return fileId(user, path)
    }

    private fun fileId(user: Pair<String, String>, path: String): Long {
        val propfind = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            "<d:prop><oc:fileid/></d:prop></d:propfind>"
        val request = Request.Builder().url(davUrl(user, path))
            .method("PROPFIND", propfind.toRequestBody("text/xml".toMediaType()))
            .header("Depth", "0").header("Authorization", user.second).build()
        val xml = http.newCall(request).execute().use { it.body.string() }
        return Regex("<oc:fileid>(\\d+)</oc:fileid>").find(xml)!!.groupValues[1].toLong()
    }

    private fun dav(user: Pair<String, String>, method: String, path: String) = send(user, method, davUrl(user, path))

    private fun send(user: Pair<String, String>, method: String, url: String) {
        http.newCall(Request.Builder().url(url).method(method, null).header("Authorization", user.second).build())
            .execute().close()
    }

    private fun davUrl(user: Pair<String, String>, path: String) =
        "$serverUrl/remote.php/dav/files/${user.first}" + path.replace(" ", "%20")

    private fun statusOf(block: suspend () -> Unit): Int? =
        assertThrows(NetworkException::class.java) { runBlocking { block() } }.httpStatus

    private companion object {
        val ADMIN = "admin" to Credentials.basic("admin", "admin")
        val BOB = "bob" to Credentials.basic("bob", "bob-Photos-2026")
        const val HTTP_OK = 200
        const val HTTP_LAST_SUCCESS = 299
        const val HTTP_FORBIDDEN = 403
        const val HTTP_PRECONDITION_FAILED = 412

        /** A 16 × 16 JPEG, so the server can make previews. */
        const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
