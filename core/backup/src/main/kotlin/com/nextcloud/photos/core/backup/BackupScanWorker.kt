/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextcloud.photos.core.data.accounts.AccountRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Keeps the backup ledgers up to date (SPEC §7.18.3): a pass for every account with backup on when MediaStore reports
 * a change (WorkManager content URI triggers, the system's `ContentObserver` that also wakes the app, as the Files
 * app's `ContentObserverWork`), and a periodic pass that also catches what no trigger reports (deletions). After each
 * pass, duplicate protection decides for the new files whether the server has them already (§7.18.4).
 *
 * Scheduled only while [BackupEngine.AVAILABLE]: until the engine is switched on nothing runs on users' devices.
 */
@HiltWorker
class BackupScanWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val scanner: BackupScanner,
    private val reconciler: BackupReconciler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        accounts.accounts.first().forEach {
            scanner.scan(it.id)
            // Duplicate protection right after the pass (SPEC §7.18.4); a server that cannot be asked leaves the
            // files waiting for the next pass. Nothing is uploaded yet.
            reconciler.reconcile(it)
        }
        // A content URI trigger fires once: listen again for the next change.
        if (inputData.getBoolean(TRIGGERED, false)) {
            WorkManager.getInstance(applicationContext)
                .enqueueUniqueWork(MEDIA_CHANGES, ExistingWorkPolicy.APPEND_OR_REPLACE, triggered())
        }
        return Result.success()
    }

    companion object {
        /** Every backup scan job carries it. */
        const val TAG = "backup-scan"
        const val MEDIA_CHANGES = "backup-scan-media"
        const val PERIODIC = "backup-scan-periodic"
        private const val TRIGGERED = "triggered"
        private const val PERIOD_HOURS = 6L
        private const val UPDATE_DELAY_SECONDS = 10L
        private const val MAX_DELAY_SECONDS = 60L

        /** Starts both jobs; does nothing while [BackupEngine.AVAILABLE] is false. */
        fun schedule(workManager: WorkManager, available: Boolean = BackupEngine.AVAILABLE) {
            if (!available) return
            workManager.enqueueUniqueWork(MEDIA_CHANGES, ExistingWorkPolicy.KEEP, triggered())
            workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic())
        }

        /** Runs after MediaStore reported new or changed photos or videos, a little later to take a burst at once. */
        fun triggered(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<BackupScanWorker>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
                    .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(UPDATE_DELAY_SECONDS, TimeUnit.SECONDS)
                    .setTriggerContentMaxDelay(MAX_DELAY_SECONDS, TimeUnit.SECONDS)
                    .build(),
            )
            .setInputData(workDataOf(TRIGGERED to true))
            .addTag(TAG)
            .build()

        fun periodic(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<BackupScanWorker>(PERIOD_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .addTag(TAG)
            .build()
    }
}
