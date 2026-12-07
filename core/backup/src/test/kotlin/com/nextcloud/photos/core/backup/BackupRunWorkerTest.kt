/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeMediaStore
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/**
 * The backup run as WorkManager runs it (SPEC §7.18.5): the worker's results (success, retry with backoff), the
 * follow-up that waits for Wi-Fi, the status it reports, and when a run goes to the foreground.
 */
@RunWith(AndroidJUnit4::class)
class BackupRunWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = FakeBackupServer()
    private val uploads = FakeUploadService()
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness
    private lateinit var tracker: BackupStatusTracker
    private lateinit var scheduler: BackupScheduler
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        backup = BackupHarness(lookup = server, filesApp = { server }, uploads = LinkedUploads(uploads, server))
        backup.settings { BackupSettings(wanted = true, setUp = true) }
        tracker = BackupStatusTracker(
            availability = backup.availability,
            store = backup.store,
            managed = backup.managedRepository,
            permissions = { backup.permission },
            databases = backup.databases,
        )
        scheduler = BackupScheduler(context, backup.store)
    }

    @After
    fun tearDown() = backup.cleanUp()

    private fun worker(manual: Boolean = false) = TestListenableWorkerBuilder<BackupRunWorker>(context)
        .setInputData(workDataOf(BackupRunWorker.ACCOUNT to backup.account.id.value, BackupRunWorker.MANUAL to manual))
        .setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = BackupRunWorker(
                    appContext,
                    workerParameters,
                    backup.accounts,
                    backup.runner,
                    tracker,
                    BackupNotifications(appContext),
                    scheduler,
                    BackupTiles(appContext),
                    backup.store,
                    { backup.now },
                )
            },
        )
        .build()

    @Test
    fun aRunUploadsAndReportsUpToDate() = runBlocking {
        val id = media.insert("DCIM/Camera/", "IMG_1.jpg", bytes = "a".toByteArray())

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        assertEquals(BackupState.UPLOADED, backup.row(id).state)
        assertEquals(BackupPhase.UP_TO_DATE, tracker.runs.value[backup.account.id]?.phase)
        assertEquals(BackupPhase.UP_TO_DATE, tracker.current(backup.account.id).phase)
    }

    @Test
    fun anUnreachableServerIsRetriedWithBackoff() = runBlocking {
        media.insert("DCIM/Camera/", "IMG_1.jpg", bytes = "a".toByteArray())
        backup.scanAndReconcile()
        uploads.failure = NetworkException(NetworkFailure.UNREACHABLE, "offline")

        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
        assertEquals(BackupPhase.WAITING_FOR_NETWORK, tracker.current(backup.account.id).phase)
    }

    @Test
    fun videosLeftOnAMeteredNetworkWaitForAnUnmeteredOne() = runBlocking {
        media.insert("DCIM/Camera/", "VID_1.mp4", video = true, bytes = "v".toByteArray())
        backup.conditions = DeviceConditions(metered = true)

        assertEquals(ListenableWorker.Result.success(), worker().doWork())

        val next = workManager.getWorkInfosForUniqueWork(BackupScheduler.name(backup.account.id)).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, next.state)
        assertEquals(NetworkType.UNMETERED, next.constraints.requiredNetworkType)
        assertEquals(BackupPhase.WAITING_FOR_WIFI, tracker.current(backup.account.id).phase)
    }

    @Test
    fun aFullServerStopsWithoutRetrying() = runBlocking {
        media.insert("DCIM/Camera/", "IMG_1.jpg", bytes = "a".toByteArray())
        uploads.failure = NetworkException(NetworkFailure.OTHER, "HTTP 507", httpStatus = 507)

        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(BackupPhase.QUOTA, tracker.current(backup.account.id).phase)
    }

    @Test
    fun largeRunsGoToTheForeground() {
        val small = BackupStatus(BackupPhase.UPLOADING, done = 0, total = 20, bytesTotal = 20 * MIB)
        assertFalse(BackupRunWorker.needsForeground(small))
        assertTrue(BackupRunWorker.needsForeground(small.copy(total = 21)))
        assertTrue(BackupRunWorker.needsForeground(small.copy(bytesTotal = 101 * MIB)))
        assertFalse(BackupRunWorker.needsForeground(small.copy(phase = BackupPhase.CHECKING, total = 500)))
    }

    private companion object {
        const val MIB = 1024L * 1024
    }
}
