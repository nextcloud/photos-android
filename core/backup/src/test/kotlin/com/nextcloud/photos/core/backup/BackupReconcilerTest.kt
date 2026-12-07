/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.backup.UploadDestination
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.testing.FakeMediaStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.security.MessageDigest

/**
 * Duplicate protection (SPEC §7.18.4) on the ledger of an in-memory MediaStore against an in-memory server: each layer,
 * re-runs that never upload again, an unreachable server, and the destination check before an upload.
 */
@RunWith(AndroidJUnit4::class)
class BackupReconcilerTest {
    private val server = FakeBackupServer()
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness

    @Before
    fun setUp() = runBlocking {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        backup = BackupHarness(lookup = server, filesApp = { server })
        backup.settings { BackupSettings(wanted = true, setUp = true) }
    }

    @After
    fun tearDown() = backup.cleanUp()

    private fun photo(
        name: String,
        bytes: ByteArray = name.toByteArray(),
        modified: Long = TIME,
        folder: String = CAMERA,
    ) = media.insert(folder, name, bytes = bytes, dateModified = modified, dateTaken = modified * MILLIS)

    private fun state(id: Long) = backup.row(id).state

    private fun matchedBy(id: Long) = backup.row(id).matchedBy

    @Test
    fun filesAppUploadsAreMatchedInItsFolderAndTheRestIsQueued() {
        val ids = (1..4).map { photo("IMG_$it.jpg", modified = TIME + it * MINUTE) }
        // The Files app uploaded the first two; Photos' own folder is another one.
        backup.settings { it.withFolder(cameraFolder(remotePath = "/Photos/Camera")) }
        ids.take(2).forEachIndexed { i, _ ->
            server.put(
                "/InstantUpload/Camera/IMG_${i + 1}.jpg",
                "IMG_${i + 1}.jpg".length.toLong(),
                TIME + (i + 1) * MINUTE,
            )
        }

        val outcome = backup.scanAndReconcile()

        assertEquals(ReconcileOutcome.Done(mapOf(BackupMatch.FILES_APP to 2), queued = 2), outcome)
        assertEquals(
            listOf(BackupState.MATCHED, BackupState.MATCHED, BackupState.QUEUED, BackupState.QUEUED),
            ids.map(::state),
        )
        val matched = backup.row(ids[0])
        assertEquals("/InstantUpload/Camera/IMG_1.jpg", matched.remotePath)
        assertEquals(server.files[0].fileId, matched.remoteFileId)
        assertEquals("/Photos/Camera/IMG_3.jpg", backup.row(ids[2]).remotePath)
    }

    @Test
    fun filesAppDateLayoutAndItsRenamedCopiesAreFound() {
        server.filesLayout = DateSubfolders.YEAR_MONTH
        val id = photo("IMG_1.jpg")
        // Another file had the name: the Files app uploaded this one as " (2)".
        server.put("/InstantUpload/Camera/2024/05/IMG_1.jpg", size = 999, lastModified = TIME - 500)
        server.put("/InstantUpload/Camera/2024/05/IMG_1 (2).jpg", size = 9, lastModified = TIME)
        backup.settings { it.withFolder(cameraFolder(remotePath = "/Photos")) }

        backup.scanAndReconcile()

        assertEquals(BackupMatch.FILES_APP, matchedBy(id))
        assertEquals("/InstantUpload/Camera/2024/05/IMG_1 (2).jpg", backup.row(id).remotePath)
    }

    @Test
    fun ownRemotePathWithTheSameSizeIsAMatch() {
        val same = photo("IMG_1.jpg")
        val other = photo("IMG_2.jpg")
        backup.settings { it.withFolder(cameraFolder(remotePath = "/Photos")) }
        server.put("/Photos/IMG_1.jpg", size = 9, lastModified = 1, originalDateTime = 1)
        server.put("/Photos/IMG_2.jpg", size = 1234, lastModified = 1, originalDateTime = 1)

        backup.scanAndReconcile()

        assertEquals(BackupMatch.REMOTE_PATH, matchedBy(same))
        assertEquals("another file has the name", BackupState.QUEUED, state(other))
    }

    @Test
    fun theOwnLedgerMatchesACopyInAnotherFolder() {
        backup.settings {
            it.withFolder(BackupFolder(relativePath = "Pictures/Edits/", name = "Edits", enabled = true))
        }
        val original = photo("IMG_1.jpg")
        backup.scanAndReconcile()
        backup.markUploaded(original, "/InstantUpload/Camera/IMG_1.jpg", fileId = 77)
        val copy = photo("IMG_1.jpg", folder = "Pictures/Edits/")

        backup.scanAndReconcile()

        assertEquals(BackupMatch.OWN_UPLOAD, matchedBy(copy))
        assertEquals(77L, backup.row(copy).remoteFileId)
        assertEquals("the copy needed no search", 1, server.searches)
    }

    @Test
    fun theServerSearchFindsAPhotoTheUserMovedOrAnotherClientUploaded() {
        val moved = photo("IMG_1.jpg", modified = TIME)
        val shifted = photo("IMG_2.jpg", modified = TIME + 100)
        val notThere = photo("IMG_3.jpg", modified = TIME + 200)
        server.put("/Holiday/best.jpg", size = 9, lastModified = TIME)
        // The server took the EXIF local time (UTC+2) for UTC; a desktop client gave it another modification time.
        server.put("/Desktop/IMG_2.jpg", size = 9, lastModified = TIME + 9999, originalDateTime = TIME + 100 + 2 * HOUR)

        val outcome = backup.scanAndReconcile() as ReconcileOutcome.Done

        assertEquals(BackupMatch.SERVER_TIME_SIZE, matchedBy(moved))
        assertEquals("/Holiday/best.jpg", backup.row(moved).remotePath)
        assertEquals(BackupMatch.SERVER_TIME_NAME, matchedBy(shifted))
        assertEquals(BackupState.QUEUED, state(notThere))
        assertEquals(1, outcome.queued)
        assertEquals("one search for the batch", 1, server.searches)
    }

    @Test
    fun aServerChecksumDecides() {
        val same = photo("IMG_1.jpg", bytes = "photo one".toByteArray(), modified = TIME)
        val sameMd5 = photo("IMG_2.jpg", bytes = "photo two".toByteArray(), modified = TIME + 10)
        val other = photo("IMG_3.jpg", bytes = "photo 333".toByteArray(), modified = TIME + 20)
        server.put("/a/x.jpg", 9, TIME, checksums = listOf("SHA256:" + hash("SHA-256", "photo one")))
        server.put("/a/y.jpg", 9, TIME + 10, checksums = listOf("ADLER32:00", "MD5:" + hash("MD5", "photo two")))
        // Same size and time, other bytes: not this photo.
        server.put("/a/z.jpg", 9, TIME + 20, checksums = listOf("SHA1:" + hash("SHA-1", "something")))

        backup.scanAndReconcile()

        assertEquals(BackupMatch.SERVER_HASH, matchedBy(same))
        assertEquals(hash("SHA-256", "photo one"), backup.row(same).contentHash)
        assertEquals(BackupMatch.SERVER_HASH, matchedBy(sameMd5))
        assertEquals(BackupState.QUEUED, state(other))
    }

    @Test
    fun aRescanNeverUploadsAgain() {
        val ids = (1..3).map { photo("IMG_$it.jpg", modified = TIME + it * MINUTE) }
        server.put("/InstantUpload/Camera/IMG_1.jpg", 9, TIME + MINUTE)
        backup.scanAndReconcile()
        server.files.clear()

        val again = backup.scanAndReconcile(force = true)

        assertEquals(ReconcileOutcome.Done(emptyMap(), queued = 0), again)
        assertEquals(listOf(BackupState.MATCHED, BackupState.QUEUED, BackupState.QUEUED), ids.map(::state))
        // A matched photo edited on the device stays as it is on the server (backup is additive).
        media.update(ids[0], "date_modified" to TIME + 50, bytes = "edited".toByteArray())
        backup.scanAndReconcile()
        assertEquals(BackupState.MATCHED, state(ids[0]))
    }

    @Test
    fun anUnreachableServerLeavesTheFilesWaiting() {
        val id = photo("IMG_1.jpg")
        server.put("/InstantUpload/Camera/IMG_1.jpg", 9, TIME)
        server.offline = true

        val failed = backup.scanAndReconcile()

        assertTrue(failed is ReconcileOutcome.Failed)
        assertEquals(BackupState.PENDING, state(id))
        server.offline = false
        backup.scanAndReconcile()
        assertEquals(BackupMatch.FILES_APP, matchedBy(id))
    }

    @Test
    fun nothingIsLookedAtWhenBackupIsOffOrManaged() {
        photo("IMG_1.jpg")
        backup.scanAndReconcile()
        backup.settings { it.copy(wanted = false) }
        assertEquals(ReconcileOutcome.NotWanted, backup.reconcile())
        backup.settings { it.copy(wanted = true) }
        backup.managed = ManagedConfiguration(disableBackup = true)
        assertEquals(ReconcileOutcome.NotWanted, backup.reconcile())
    }

    @Test
    fun manyFilesGoInBatchesWithOneSearchPerStretchOfTime() {
        val count = BackupReconciler.BATCH * 2 + 1
        repeat(count) { photo("IMG_$it.jpg", modified = TIME + it) }

        val outcome = backup.scanAndReconcile() as ReconcileOutcome.Done

        assertEquals(count, outcome.queued)
        assertEquals(3, server.searches)
        assertTrue(backup.rows().all { it.state == BackupState.QUEUED })
    }

    @Test
    fun theDestinationIsCheckedRightBeforeAnUpload() {
        val free = photo("IMG_1.jpg")
        val taken = photo("IMG_2.jpg", modified = TIME + 10)
        val appeared = photo("IMG_3.jpg", modified = TIME + 20)
        backup.scanAndReconcile()
        server.put("/InstantUpload/Camera/IMG_2.jpg", size = 5000, lastModified = 1, originalDateTime = 1)
        server.put("/InstantUpload/Camera/IMG_3.jpg", size = 9, lastModified = 1, originalDateTime = 1)

        assertEquals(UploadDestination.Free("/InstantUpload/Camera/IMG_1.jpg"), backup.destination(free))
        assertEquals(UploadDestination.Free("/InstantUpload/Camera/IMG_2 (2).jpg"), backup.destination(taken))
        assertTrue(backup.destination(appeared) is UploadDestination.Exists)
        assertEquals(BackupMatch.DESTINATION, matchedBy(appeared))
        assertNull(backup.row(free).matchedBy)
    }

    private fun cameraFolder(remotePath: String) =
        BackupFolder(relativePath = CAMERA, name = "Camera", enabled = true, remotePath = remotePath)

    private fun hash(algorithm: String, text: String) =
        MessageDigest.getInstance(algorithm).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val CAMERA = "DCIM/Camera/"
        const val TIME = 1_714_566_645L
        const val MILLIS = 1000L
        const val HOUR = 3600L
        const val MINUTE = 60L
    }
}
