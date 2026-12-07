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
import com.nextcloud.photos.core.domain.backup.UploadDestination
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.PhotosConfigService
import com.nextcloud.photos.core.network.backup.LibraryBackupLookupService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.FakeMediaStore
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
import kotlin.random.Random

/**
 * The Files coexistence acceptance test of SPEC §7.18.4 against a real Nextcloud (scripts/test-server.sh; skipped
 * unless -Pphotos.testServer=<url> is given): a library half uploaded by the Files app's auto upload, then Photos
 * backup turned on, gives **zero new uploads** for those photos.
 *
 * The Files app is simulated by what its auto upload leaves on the server: the original file names below
 * `/InstantUpload/<device folder>` (optionally in year/month folders), `X-OC-MTime` set to the file's modification
 * time, no checksum, and " (2)" when the name was taken by another file. What the real Files app does on a device is
 * in docs/BACKUP-COEXISTENCE-TEST.md.
 */
@RunWith(AndroidJUnit4::class)
class FilesCoexistenceServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** A device folder of its own per run, so its Files folder `/InstantUpload/<name>` is new on the shared server. */
    private val name = "Cam${System.currentTimeMillis()}"
    private val deviceFolder = "DCIM/$name/"
    private val filesFolder = "/InstantUpload/$name"
    private val photosFolder = "/Photos-$name"
    private val movedFolder = "/Moved-$name"
    private val http = OkHttpClient()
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
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        listOf(filesFolder, photosFolder, movedFolder).forEach { dav("DELETE", it) }
        backup.cleanUp()
    }

    @Test
    fun aLibraryHalfUploadedByTheFilesAppGivesZeroNewUploads() {
        val photos = (1..HALF * 2).map { photo("IMG_2024050$it.jpg", modified = TIME + it * MINUTE) }
        val byFiles = photos.take(HALF)
        // The Files app's auto upload had the first half; one of them found its name taken by another file.
        dav("MKCOL", BackupFolder.FILES_INSTANT_UPLOAD)
        dav("MKCOL", filesFolder)
        upload("$filesFolder/${byFiles[0].name}", byFiles[0])
        upload("$filesFolder/${byFiles[1].name}", byFiles[1])
        upload("$filesFolder/${byFiles[2].name}", Random.nextBytes(OTHER_SIZE), TIME)
        upload("$filesFolder/${byFiles[2].name.replace(".jpg", " (2).jpg")}", byFiles[2])
        // The user moved the last one somewhere else afterwards.
        dav("MKCOL", movedFolder)
        upload("$movedFolder/holiday.jpg", byFiles[3])
        // Photos backup goes to another folder than the Files app.
        backup.settings {
            BackupSettings(wanted = true, setUp = true).withFolder(
                BackupFolder(relativePath = deviceFolder, name = name, enabled = true, remotePath = photosFolder),
            )
        }

        val first = backup.scanAndReconcile() as ReconcileOutcome.Done

        assertEquals(mapOf(BackupMatch.FILES_APP to 3, BackupMatch.SERVER_TIME_SIZE to 1), first.matched)
        assertEquals("only the photos the Files app never uploaded", HALF, first.queued)
        byFiles.forEach { assertEquals(it.name, BackupState.MATCHED, backup.row(it.id).state) }
        photos.drop(HALF).forEach { assertEquals(it.name, BackupState.QUEUED, backup.row(it.id).state) }
        assertEquals("$filesFolder/IMG_20240503 (2).jpg", backup.row(byFiles[2].id).remotePath)
        assertEquals("$movedFolder/holiday.jpg", backup.row(byFiles[3].id).remotePath)

        // A re-scan changes nothing and never queues a matched photo again.
        assertEquals(ReconcileOutcome.Done(emptyMap(), queued = 0), backup.scanAndReconcile(force = true))
        // Layer 5: the queued photos go to Photos' folder under their own names.
        val next = photos[HALF]
        assertEquals(UploadDestination.Free("$photosFolder/${next.name}"), backup.destination(next.id))
    }

    @Test
    fun theFilesAppsDateFoldersAndItsSameFolderAreFound() {
        val photo = photo("IMG_1.jpg", modified = TIME)
        val other = photo("IMG_2.jpg", modified = TIME + MINUTE)
        // Files' auto upload with "Use subfolders" (year/month); Photos uses the same folder, without date folders.
        dav("MKCOL", BackupFolder.FILES_INSTANT_UPLOAD)
        dav("MKCOL", filesFolder)
        dav("MKCOL", "$filesFolder/2024")
        dav("MKCOL", "$filesFolder/2024/05")
        upload("$filesFolder/2024/05/IMG_1.jpg", photo)
        // A file of that name but other bytes is in Photos' own path: not this photo.
        upload("$filesFolder/IMG_2.jpg", Random.nextBytes(OTHER_SIZE), OLDER)
        backup.settings {
            BackupSettings(wanted = true, setUp = true).withFolder(
                BackupFolder(relativePath = deviceFolder, name = name, enabled = true, remotePath = filesFolder),
            )
        }

        backup.scanAndReconcile()

        assertEquals(BackupMatch.FILES_APP, backup.row(photo.id).matchedBy)
        assertEquals(BackupState.QUEUED, backup.row(other.id).state)
        assertEquals(UploadDestination.Free("$filesFolder/IMG_2 (2).jpg"), backup.destination(other.id))
    }

    @Test
    fun aServerChecksumConfirmsOrRefusesAMatch() {
        val same = photo("IMG_1.jpg", modified = TIME)
        val other = photo("IMG_2.jpg", modified = TIME + MINUTE)
        dav("MKCOL", movedFolder)
        // Another client (with OC-Checksum) uploaded the first; the second has the same size and time but other bytes.
        upload("$movedFolder/a.jpg", same, checksum = "SHA256:" + sha256(same.bytes))
        upload("$movedFolder/b.jpg", other, checksum = "SHA256:" + sha256(Random.nextBytes(PHOTO_SIZE)))
        backup.settings {
            BackupSettings(wanted = true, setUp = true).withFolder(
                BackupFolder(relativePath = deviceFolder, name = name, enabled = true, remotePath = photosFolder),
            )
        }

        backup.scanAndReconcile()

        assertEquals(BackupMatch.SERVER_HASH, backup.row(same.id).matchedBy)
        assertEquals(BackupState.QUEUED, backup.row(other.id).state)
        assertTrue(backup.row(same.id).remoteFileId != null)
    }

    private class Photo(val id: Long, val name: String, val bytes: ByteArray, val modified: Long)

    private fun photo(fileName: String, modified: Long): Photo {
        val bytes = Random.nextBytes(PHOTO_SIZE)
        val id = media.insert(
            deviceFolder,
            fileName,
            bytes = bytes,
            dateModified = modified,
            dateTaken =
                modified * MILLIS,
        )
        return Photo(id, fileName, bytes, modified)
    }

    /** As the Files app uploads: the bytes as they are, `X-OC-MTime` the file's modification time. */
    private fun upload(path: String, photo: Photo, checksum: String? = null) =
        upload(path, photo.bytes, photo.modified, checksum)

    private fun upload(path: String, bytes: ByteArray, modified: Long, checksum: String? = null) {
        val request = request(path).put(bytes.toRequestBody()).header("X-OC-MTime", modified.toString())
        checksum?.let { request.header("OC-Checksum", it) }
        http.newCall(request.build()).execute().use { assertTrue("PUT $path: ${it.code}", it.isSuccessful) }
    }

    private fun dav(method: String, path: String) {
        http.newCall(request(path).method(method, null).build()).execute().close()
    }

    private fun request(path: String) = Request.Builder()
        .url("$serverUrl/remote.php/dav/files/$USER" + path.split('/').joinToString("/") { Uri.encode(it) })
        .header("Authorization", Credentials.basic(USER, PASSWORD))

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val USER = "admin"
        const val PASSWORD = "admin"
        const val HALF = 4
        const val PHOTO_SIZE = 2048
        const val OTHER_SIZE = 1000
        const val OLDER = 1_600_000_000L
        const val TIME = 1_714_566_645L
        const val MINUTE = 60L
        const val MILLIS = 1000L
    }
}
