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
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.PhotosConfigService
import com.nextcloud.photos.core.network.backup.LibraryBackupLookupService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.FakeMediaStore
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * "Free up space" against a real Nextcloud (scripts/test-server.sh; skipped unless -Pphotos.testServer=<url> is given),
 * SPEC §7.18.8: the server's listing (`oc:fileid`, size, `oc:checksums`) decides. A file the server has with the same
 * size is offered, one removed, replaced or changed on the server stays, and the last check compares the checksum the
 * server keeps from `OC-Checksum`. Nothing is deleted on the server.
 */
@RunWith(AndroidJUnit4::class)
class FreeUpServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "FreeUp${System.currentTimeMillis()}"
    private val deviceFolder = "DCIM/$name/"
    private val remoteFolder = "/InstantUpload/$name"
    private val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.MINUTES).build()
    private val noKeep = FreeUpOptions(FreeUpKeepPeriod.NONE, keepFavorites = false)
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        val certificates = CertificateTrust(context)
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
        )
        backup.settings {
            BackupSettings(wanted = true, setUp = true)
                .withFolder(BackupFolder(relativePath = deviceFolder, name = name, enabled = true))
        }
        dav("MKCOL", "/InstantUpload")
        dav("MKCOL", remoteFolder)
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        dav("DELETE", remoteFolder)
        backup.cleanUp()
    }

    @Test
    fun theServersListingAndChecksumsDecide() {
        val names = listOf("kept.jpg", "removed.jpg", "replaced.jpg", "resized.jpg", "checksum.jpg", "otherSum.jpg")
        // Each its own time, so that duplicate protection matches each with its own copy.
        val ids = names.withIndex().associate { (index, file) ->
            val bytes = bytes(file)
            val time = TIME + index * MINUTE
            val id = media.insert(deviceFolder, file, bytes = bytes, dateModified = time, dateTaken = time * MILLIS)
            put("$remoteFolder/$file", bytes, if (file == "checksum.jpg") "SHA256:${sha256(bytes)}" else null, time)
            file to id
        }
        backup.scanAndReconcile()
        assertTrue(ids.values.all { backup.row(it).state == BackupState.MATCHED })

        // After the backup, on the server: one deleted, one replaced (a new file id), one with other bytes.
        dav("DELETE", "$remoteFolder/removed.jpg")
        dav("DELETE", "$remoteFolder/replaced.jpg")
        put("$remoteFolder/replaced.jpg", bytes("replaced.jpg"), null, TIME + 2 * MINUTE)
        put("$remoteFolder/resized.jpg", bytes("resized.jpg") + 1, null, TIME + 3 * MINUTE)
        // Same size and file id, but the server's checksum says other bytes: only the last check sees it.
        put("$remoteFolder/otherSum.jpg", bytes("otherSum.jpg"), "SHA256:${sha256("other".toByteArray())}", TIME)

        val plan = runBlocking { backup.freeUp.plan(backup.account, noKeep) }

        val offered = setOf("kept.jpg", "checksum.jpg", "otherSum.jpg").map { ids.getValue(it) }.toSet()
        assertEquals(offered, plan.candidates.map { it.mediaStoreId }.toSet())
        assertEquals(3, plan.kept.getValue(FreeUpKeepReason.NOT_VERIFIED).count)

        val last = runBlocking { backup.freeUp.recheck(backup.account, offered, noKeep) }

        assertEquals(
            setOf("kept.jpg", "checksum.jpg").map { ids.getValue(it) }.toSet(),
            last.candidates.map { it.mediaStoreId }.toSet(),
        )
        assertEquals(1, last.kept.getValue(FreeUpKeepReason.NOT_VERIFIED).count)
        // Only reads: every file is still there.
        assertTrue(exists("$remoteFolder/kept.jpg") && exists("$remoteFolder/checksum.jpg"))
    }

    private fun bytes(file: String) = "Nextcloud Photos free up test $file".toByteArray()

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun put(path: String, bytes: ByteArray, checksum: String?, time: Long) {
        val request = request(path).put(bytes.toRequestBody()).header("X-OC-MTime", time.toString())
        checksum?.let { request.header("OC-Checksum", it) }
        http.newCall(request.build()).execute().use { check(it.isSuccessful) { "PUT $path: ${it.code}" } }
    }

    private fun exists(path: String) =
        http.newCall(request(path).method("PROPFIND", null).header("Depth", "0").build()).execute().use {
            it.isSuccessful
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
        const val TIME = 1_764_900_000L
        const val MILLIS = 1000L
        const val MINUTE = 60L
    }
}
