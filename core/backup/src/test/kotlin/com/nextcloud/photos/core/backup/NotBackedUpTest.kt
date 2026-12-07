/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeMediaStore
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * What the backup screen (SPEC §7.18.6) and the Library's device photos (§7.18.7) read from the ledger, and "Back up
 * now" on chosen photos: they go first, and a failed one is tried again.
 */
@RunWith(AndroidJUnit4::class)
class NotBackedUpTest {
    private val server = FakeBackupServer()
    private val uploads = FakeUploadService()
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness
    private lateinit var source: LedgerNotBackedUp

    @Before
    fun setUp() {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        backup = BackupHarness(lookup = server, filesApp = { server }, uploads = LinkedUploads(uploads, server))
        backup.settings { BackupSettings(wanted = true, setUp = true) }
        source = LedgerNotBackedUp(
            availability = backup.availability,
            store = backup.store,
            managed = backup.managedRepository,
            permissions = { backup.permission },
            ledger = backup.ledger,
        )
    }

    @After
    fun tearDown() = backup.cleanUp()

    private fun photo(name: String, modified: Long, video: Boolean = false) = media.insert(
        CAMERA,
        name,
        video = video,
        bytes = name.toByteArray(),
        dateModified = modified,
        dateTaken = modified * MILLIS,
    )

    private fun library() = runBlocking { source.library(backup.account.id).first() }

    private fun all() = runBlocking { source.all(backup.account.id).first() }

    @Test
    fun whatIsNotOnTheServerShowsNewestFirst() {
        val old = photo("IMG_1.jpg", TIME)
        val new = photo("IMG_2.jpg", TIME + MINUTE)
        val onServer = photo("IMG_3.jpg", TIME + 2 * MINUTE)
        server.put("/InstantUpload/Camera/IMG_3.jpg", "IMG_3.jpg".length.toLong(), TIME + 2 * MINUTE)
        backup.scanAndReconcile()

        assertEquals(BackupState.MATCHED, backup.row(onServer).state)
        assertEquals(listOf(new, old), library().map { it.mediaStoreId })
        assertEquals(listOf(new, old), all().map { it.mediaStoreId })
        val counts = runBlocking { backup.ledger.counts(backup.account.id).first() }
        assertEquals(mapOf(BackupState.QUEUED to 2, BackupState.MATCHED to 1), counts)
        val folders = runBlocking { backup.ledger.folderCounts(backup.account.id).first() }
        assertEquals(mapOf(CAMERA to counts), folders)
    }

    @Test
    fun nothingShowsWhileBackupIsOffOrCannotReadThePhotos() {
        photo("IMG_1.jpg", TIME)
        backup.scanAndReconcile()
        assertEquals(1, library().size)

        backup.settings { it.copy(showInLibrary = false) }
        assertEquals("the option hides them in the Library only", 0, library().size)
        assertEquals(1, all().size)

        backup.settings { it.copy(showInLibrary = true, wanted = false) }
        assertEquals(0, library().size)
        assertEquals(0, all().size)

        backup.settings { it.copy(wanted = true) }
        backup.permission = MediaPermissionState(MediaAccess.NONE, location = false)
        assertEquals(0, library().size)

        backup.permission = MediaPermissionState(MediaAccess.FULL, location = true)
        backup.engineOn = false
        assertEquals(0, library().size)
    }

    @Test
    fun chosenPhotosGoFirstAndAFailedOneIsTriedAgain() {
        val ids = (1..3).map { photo("IMG_$it.jpg", TIME + it * MINUTE) }
        uploads.failure = NetworkException(NetworkFailure.OTHER, "HTTP 403", httpStatus = FORBIDDEN)
        backup.run()
        assertTrue(ids.all { backup.row(it).state == BackupState.FAILED })
        val failed = runBlocking { backup.ledger.failed(backup.account.id).first() }
        assertEquals(3, failed.size)
        assertTrue(failed.all { it.lastError == "REJECTED" })

        // "Back up now" on the newest one: it is tried again, first, and the others stay failed.
        uploads.failure = null
        uploads.calls.clear()
        runBlocking { backup.ledger.retry(backup.account.id, listOf(ids[2])) }
        backup.priority.add(backup.account.id, listOf(ids[2]))
        backup.run()

        assertEquals(listOf("PUT /InstantUpload/Camera/IMG_3.jpg"), uploads.calls)
        assertEquals(BackupState.UPLOADED, backup.row(ids[2]).state)
        assertEquals(BackupState.FAILED, backup.row(ids[0]).state)
        assertEquals(emptySet<Long>(), backup.priority.of(backup.account.id))
        assertEquals(listOf(ids[1], ids[0]), all().map { it.mediaStoreId })
    }

    @Test
    fun aChosenPhotoIsUploadedBeforeOlderOnes() {
        val ids = (1..3).map { photo("IMG_$it.jpg", TIME + it * MINUTE) }
        backup.priority.add(backup.account.id, listOf(ids[2]))

        backup.run()

        assertEquals(
            listOf(
                "PUT /InstantUpload/Camera/IMG_3.jpg",
                "PUT /InstantUpload/Camera/IMG_1.jpg",
                "PUT /InstantUpload/Camera/IMG_2.jpg",
            ),
            uploads.calls,
        )
    }

    private companion object {
        const val CAMERA = "DCIM/Camera/"
        const val TIME = 1_780_000_000L
        const val MINUTE = 60L
        const val MILLIS = 1000L
        const val FORBIDDEN = 403
    }
}
