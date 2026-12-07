/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeMediaStore
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import kotlin.random.Random

/**
 * Backup runs (SPEC §7.18.5) on an in-memory MediaStore against an in-memory server: the whole path from a MediaStore
 * pass through duplicate protection to uploads recorded as `UPLOADED`, the times sent, chunked uploads that resume
 * after a lost connection or an interrupted run, the destination check right before each upload, "Wi-Fi only",
 * battery saver, a full server, refused files and what keeps a run from starting.
 */
@RunWith(AndroidJUnit4::class)
class BackupRunnerTest {
    private val server = FakeBackupServer()
    private val uploads = FakeUploadService()
    private val linked = LinkedUploads(uploads, server)
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness

    @Before
    fun setUp() {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        backup = BackupHarness(lookup = server, filesApp = { server }, uploads = linked)
        backup.settings { BackupSettings(wanted = true, setUp = true) }
    }

    @After
    fun tearDown() = backup.cleanUp()

    private fun photo(
        name: String,
        bytes: ByteArray = name.toByteArray(),
        modified: Long = TIME,
        video: Boolean = false,
    ) = media.insert(CAMERA, name, video = video, bytes = bytes, dateModified = modified, dateTaken = modified * MILLIS)

    @Test
    fun aRunUploadsWhatTheServerDoesNotHaveAndRecordsIt() {
        val ids = (1..3).map { photo("IMG_$it.jpg", modified = TIME + it * MINUTE) }
        // The Files app uploaded the first one already.
        server.put("/InstantUpload/Camera/IMG_1.jpg", "IMG_1.jpg".length.toLong(), TIME + MINUTE)

        val result = backup.run()

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 2, failed = 0), result)
        assertEquals(BackupState.MATCHED, backup.row(ids[0]).state)
        assertEquals(BackupMatch.FILES_APP, backup.row(ids[0]).matchedBy)
        for (i in 1..2) {
            val row = backup.row(ids[i])
            assertEquals(BackupState.UPLOADED, row.state)
            assertEquals("/InstantUpload/Camera/IMG_${i + 1}.jpg", row.remotePath)
            assertNotNull(row.remoteFileId)
            assertNotNull(row.remoteEtag)
            assertArrayEquals("IMG_${i + 1}.jpg".toByteArray(), uploads.files.getValue(row.remotePath!!))
            // X-OC-MTime and X-OC-CTime as the Files app sends them (the file's times; MediaStore's here).
            assertEquals(TIME + (i + 1) * MINUTE, uploads.modifiedTimes[row.remotePath])
            assertEquals(TIME + (i + 1) * MINUTE, uploads.createdTimes[row.remotePath])
        }
        assertEquals(
            listOf("PUT /InstantUpload/Camera/IMG_2.jpg", "PUT /InstantUpload/Camera/IMG_3.jpg"),
            uploads.calls,
        )
        val last = backup.reported.last()
        assertEquals(BackupPhase.UP_TO_DATE, last.phase)
        assertEquals(2, last.done)
        assertEquals(2, last.total)
    }

    @Test
    fun anotherRunUploadsNothingAgain() {
        (1..3).forEach { photo("IMG_$it.jpg", modified = TIME + it * MINUTE) }
        backup.run()
        uploads.calls.clear()

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 0, failed = 0), backup.run(manual = true))
        assertEquals(emptyList<String>(), uploads.calls)
        assertTrue(backup.rows().all { it.state == BackupState.UPLOADED })
    }

    @Test
    fun aFileThatAppearedAtTheDestinationIsNotUploaded() {
        val same = photo("IMG_1.jpg")
        val other = photo("IMG_2.jpg", modified = TIME + MINUTE)
        backup.scanAndReconcile()
        // Meanwhile another client put the same file at the first path and another file at the second.
        server.put("/InstantUpload/Camera/IMG_1.jpg", "IMG_1.jpg".length.toLong(), TIME)
        server.put("/InstantUpload/Camera/IMG_2.jpg", 999, TIME)
        uploads.files["/InstantUpload/Camera/IMG_2.jpg"] = ByteArray(999)

        backup.run()

        assertEquals(BackupState.MATCHED, backup.row(same).state)
        assertEquals(BackupMatch.DESTINATION, backup.row(same).matchedBy)
        // The other file keeps its name: this one gets the Files app's " (2)".
        assertEquals(BackupState.UPLOADED, backup.row(other).state)
        assertEquals("/InstantUpload/Camera/IMG_2 (2).jpg", backup.row(other).remotePath)
        assertEquals(listOf("PUT /InstantUpload/Camera/IMG_2 (2).jpg"), uploads.calls)
    }

    @Test
    fun aLostConnectionResumesTheChunkedUploadWhereItStopped() {
        val bytes = Random(1).nextBytes((ChunkPlan.CHUNK_SIZE * 2 + CHUNK_REST).toInt())
        val id = photo("VID_1.mp4", bytes = bytes, video = true)
        uploads.failChunk = 2

        assertEquals(RunResult.Retry(BackupPhase.WAITING_FOR_NETWORK), backup.run())
        val waiting = backup.row(id)
        assertEquals(BackupState.QUEUED, waiting.state)
        assertNotNull(waiting.chunkUploadId)
        assertEquals(1, waiting.attempts)
        assertEquals(BackupUploader.RETRYING, waiting.lastError)
        uploads.calls.clear()

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 1, failed = 0), backup.run())

        // Only what the server did not have whole went again: chunk 1 stayed.
        assertEquals(
            listOf("LIST ${waiting.chunkUploadId}", "CHUNK 2", "CHUNK 3", "MOVE /InstantUpload/Camera/VID_1.mp4"),
            uploads.calls,
        )
        assertArrayEquals(bytes, uploads.files.getValue("/InstantUpload/Camera/VID_1.mp4"))
        val done = backup.row(id)
        assertEquals(BackupState.UPLOADED, done.state)
        assertNull(done.chunkUploadId)
        assertNull(done.lastError)
        assertEquals(TIME, uploads.createdTimes["/InstantUpload/Camera/VID_1.mp4"])
    }

    @Test
    fun anInterruptedRunLeavesTheUploadToResume() = runBlocking {
        val bytes = Random(2).nextBytes((ChunkPlan.CHUNK_SIZE * 2 + CHUNK_REST).toInt())
        val id = photo("VID_2.mp4", bytes = bytes, video = true)
        linked.holdChunk = 2
        val run = async(Dispatchers.IO) { backup.runner.run(backup.account, manual = false) }
        linked.holding.await()

        // Paused, cancelled, or the process is going away.
        run.cancel()
        runCatching { run.await() }
        val waiting = backup.row(id)
        assertEquals(BackupState.QUEUED, waiting.state)
        assertNotNull(waiting.chunkUploadId)
        assertEquals("Not counted as a failed attempt", 0, waiting.attempts)

        // A process that died leaves the row UPLOADING: the next run takes it as well.
        backup.markUploading(id)
        linked.holdChunk = null
        uploads.calls.clear()
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 1, failed = 0), backup.run())
        assertEquals(listOf("LIST ${waiting.chunkUploadId}", "CHUNK 2", "CHUNK 3"), uploads.calls.take(3))
        assertArrayEquals(bytes, uploads.files.getValue("/InstantUpload/Camera/VID_2.mp4"))
        assertEquals(BackupState.UPLOADED, backup.row(id).state)
    }

    @Test
    fun onAMeteredNetworkVideosWaitForWifi() {
        val photoId = photo("IMG_1.jpg")
        val videoId = photo("VID_1.mp4", modified = TIME + MINUTE, video = true)
        backup.conditions = DeviceConditions(metered = true)

        assertEquals(RunResult.Done(BackupPhase.WAITING_FOR_WIFI, uploaded = 1, failed = 0), backup.run())
        assertEquals(BackupState.UPLOADED, backup.row(photoId).state)
        assertEquals(BackupState.QUEUED, backup.row(videoId).state)

        backup.conditions = DeviceConditions(metered = false)
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 1, failed = 0), backup.run())
        assertEquals(BackupState.UPLOADED, backup.row(videoId).state)
    }

    @Test
    fun batterySaverWaitsUnlessTheUserAsked() {
        val id = photo("IMG_1.jpg")
        backup.conditions = DeviceConditions(batterySaver = true)

        assertEquals(RunResult.Retry(BackupPhase.BATTERY_SAVER), backup.run())
        assertEquals(emptyList<String>(), uploads.calls)

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 1, failed = 0), backup.run(manual = true))
        assertEquals(BackupState.UPLOADED, backup.row(id).state)
    }

    @Test
    fun dataSaverOnAMeteredNetworkAndNoNetworkWait() {
        photo("IMG_1.jpg")
        backup.conditions = DeviceConditions(metered = true, dataSaver = true)
        assertEquals(RunResult.Retry(BackupPhase.DATA_SAVER), backup.run(manual = true))
        backup.conditions = DeviceConditions(connected = false)
        assertEquals(RunResult.Retry(BackupPhase.WAITING_FOR_NETWORK), backup.run())
        assertEquals(emptyList<String>(), uploads.calls)
    }

    @Test
    fun aFullServerStopsTheRunAndTheFilesWait() {
        val id = photo("IMG_1.jpg")
        photo("IMG_2.jpg", modified = TIME + MINUTE)
        uploads.failure = status(INSUFFICIENT_STORAGE)

        assertEquals(RunResult.Stopped(BackupPhase.QUOTA), backup.run())
        assertEquals(BackupState.QUEUED, backup.row(id).state)
        assertEquals(UploadError.QUOTA.name, backup.row(id).lastError)
        assertEquals("One request, then the run stopped", 1, uploads.calls.size)

        uploads.failure = null
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 2, failed = 0), backup.run())
    }

    @Test
    fun aRefusedFileFailsUntilTheUserTriesAgain() {
        val ids = listOf(photo("IMG_1.jpg"), photo("IMG_2.jpg", modified = TIME + MINUTE))
        uploads.failure = status(FORBIDDEN)

        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 0, failed = 2), backup.run())
        ids.forEach {
            assertEquals(BackupState.FAILED, backup.row(it).state)
            assertEquals(UploadError.REJECTED.name, backup.row(it).lastError)
        }

        // The server allows them now, but a run of its own does not try failed files again.
        uploads.failure = null
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 0, failed = 0), backup.run())

        // "Back up now" does.
        assertEquals(RunResult.Done(BackupPhase.UP_TO_DATE, uploaded = 2, failed = 0), backup.run(manual = true))
        ids.forEach { assertEquals(BackupState.UPLOADED, backup.row(it).state) }
    }

    @Test
    fun aFileThatChangedBeforeItsUploadIsLookedAtAgain() {
        val id = photo("IMG_1.jpg")
        backup.scanAndReconcile()
        media.update(id, "date_modified" to TIME + MINUTE, bytes = "changed".toByteArray())
        val row = backup.row(id)

        val outcome = runBlocking { backup.uploader.upload(backup.account, row) {} }

        assertEquals(BackupUploadOutcome.Changed, outcome)
        assertEquals(BackupState.PENDING, backup.row(id).state)
        assertEquals(emptyList<String>(), uploads.calls)
        // The next run uploads the new bytes.
        backup.run()
        assertArrayEquals("changed".toByteArray(), uploads.files.getValue("/InstantUpload/Camera/IMG_1.jpg"))
    }

    @Test
    fun nothingRunsWhenOffPausedTurnedOffByMdmOrWithoutAccess() {
        photo("IMG_1.jpg")
        backup.engineOn = false
        assertEquals(RunResult.NotWanted(BackupPhase.OFF), backup.run())
        backup.engineOn = true
        backup.settings { it.copy(paused = true) }
        assertEquals(RunResult.NotWanted(BackupPhase.PAUSED), backup.run())
        backup.settings { it.copy(paused = false) }
        backup.managed = ManagedConfiguration(disableBackup = true)
        assertEquals(RunResult.NotWanted(BackupPhase.MANAGED_OFF), backup.run(manual = true))
        backup.managed = ManagedConfiguration()
        backup.permission = MediaPermissionState(MediaAccess.NONE, location = false)
        assertEquals(RunResult.NotWanted(BackupPhase.NO_PERMISSION), backup.run())
        backup.settings { it.copy(wanted = false) }
        assertEquals(RunResult.NotWanted(BackupPhase.OFF), backup.run())
        assertEquals(emptyList<String>(), uploads.calls)
        assertFalse(backup.rows().any { it.state == BackupState.UPLOADED })
    }

    private fun status(code: Int) = NetworkException(NetworkFailure.OTHER, "HTTP $code", httpStatus = code)

    private companion object {
        const val CAMERA = "DCIM/Camera/"
        const val TIME = 1_780_000_000L
        const val MINUTE = 60L
        const val MILLIS = 1000L
        const val CHUNK_REST = 1234L
        const val FORBIDDEN = 403
        const val INSUFFICIENT_STORAGE = 507
    }
}
