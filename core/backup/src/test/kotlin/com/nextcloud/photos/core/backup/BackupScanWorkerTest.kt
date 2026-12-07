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
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The ledger's passes are scheduled only once the backup engine is on (SPEC §7.18.3, `BackupEngine.AVAILABLE`). */
@RunWith(AndroidJUnit4::class)
class BackupScanWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
    }

    @Test
    fun nothingIsScheduledWhileBackupIsOff() {
        assertFalse(BackupEngine.AVAILABLE)
        BackupScanWorker.schedule(workManager)
        assertEquals(emptyList<Any>(), workManager.getWorkInfosByTag(BackupScanWorker.TAG).get())
    }

    @Test
    fun onceOnMediaChangesAndThePeriodicPassAreScheduled() {
        BackupScanWorker.schedule(workManager, available = true)
        assertEquals(1, workManager.getWorkInfosForUniqueWork(BackupScanWorker.MEDIA_CHANGES).get().size)
        assertEquals(1, workManager.getWorkInfosForUniqueWork(BackupScanWorker.PERIODIC).get().size)

        val triggers = BackupScanWorker.triggered().workSpec.constraints.contentUriTriggers.map { it.uri }
        assertTrue(MediaStore.Images.Media.EXTERNAL_CONTENT_URI in triggers)
        assertTrue(MediaStore.Video.Media.EXTERNAL_CONTENT_URI in triggers)
        assertTrue(
            BackupScanWorker.triggered().workSpec.constraints.contentUriTriggers.all {
                it.isTriggeredForDescendants
            },
        )
    }
}
