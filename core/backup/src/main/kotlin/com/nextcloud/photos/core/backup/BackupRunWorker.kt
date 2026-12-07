/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * One backup run of an account (SPEC §7.18.5, [BackupRunner]). When more than [FOREGROUND_ITEMS] files or
 * [FOREGROUND_BYTES] wait, it runs as a foreground service (type `dataSync`, as the Files app's auto upload) with the
 * progress notification; smaller runs stay in the background. Its progress is also the work's progress
 * (`setProgress`). Connection problems, battery saver and data saver retry with exponential backoff; a stop that
 * needs the user (server full, login) shows a notification.
 */
@HiltWorker
@Suppress("LongParameterList") // the run, what shows it and what it records
class BackupRunWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val runner: BackupRunner,
    private val tracker: BackupStatusTracker,
    private val notifications: BackupNotifications,
    private val scheduler: BackupScheduler,
    private val tiles: BackupTiles,
    private val store: BackupSettingsStore,
    private val clock: BackupClock,
) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(AccountId(inputData.getString(ACCOUNT).orEmpty()), null, BackupStatus(BackupPhase.CHECKING))

    override suspend fun doWork(): Result {
        val id = AccountId(inputData.getString(ACCOUNT) ?: return Result.failure())
        val account = accounts.get(id) ?: return Result.success()
        val manual = inputData.getBoolean(MANUAL, false)
        val latest = MutableStateFlow<BackupStatus?>(null)
        tiles.refresh()
        val result = coroutineScope {
            val ui = launch {
                var foreground = false
                latest.filterNotNull().collectLatest { status ->
                    if (!foreground && needsForeground(status)) foreground = true
                    if (foreground) {
                        val name = account.displayName.takeIf { accounts.accounts.first().size > 1 }
                        runCatching { setForeground(foregroundInfo(id, name, status)) }
                            .onFailure {
                                // Android 12+ refuses a foreground service started from the background in some
                                // states; the run goes on as normal work.
                                PhotosLog.w(TAG, "Cannot show the backup notification", it)
                            }
                    }
                    setProgress(progressData(status))
                    delay(NOTIFY_EVERY_MS)
                }
            }
            try {
                runner.run(account, manual) { status ->
                    tracker.report(id, status)
                    latest.value = status
                }
            } finally {
                ui.cancel()
            }
        }
        tiles.refresh()
        PhotosLog.i(TAG, "Backup run: $result")
        return when (result) {
            is RunResult.Done -> {
                store.setLastRun(id, clock.now())
                if (result.phase == BackupPhase.WAITING_FOR_WIFI) scheduler.waitForUnmetered(id)
                if (result.failed > 0) notifications.problem(id, result.phase, result.failed)
                Result.success()
            }

            is RunResult.NotWanted -> Result.success()

            is RunResult.Retry -> Result.retry()

            is RunResult.Stopped -> {
                notifications.problem(id, result.phase)
                Result.success()
            }
        }
    }

    private fun foregroundInfo(account: AccountId, accountName: String?, status: BackupStatus): ForegroundInfo {
        val notification = notifications.progress(account, accountName, status)
        val notificationId = notifications.progressId(account)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val ACCOUNT = "account"
        const val MANUAL = "manual"

        /** The work's progress (`WorkInfo.progress`). */
        const val PROGRESS_PHASE = "phase"
        const val PROGRESS_DONE = "done"
        const val PROGRESS_TOTAL = "total"

        /** A run with more than this many files, or [FOREGROUND_BYTES], is a foreground service (SPEC §7.18.5). */
        const val FOREGROUND_ITEMS = 20
        const val FOREGROUND_BYTES = 100L * 1024 * 1024
        private const val TAG = "BackupRunWorker"
        private const val NOTIFY_EVERY_MS = 1_000L

        fun needsForeground(status: BackupStatus): Boolean = status.phase == BackupPhase.UPLOADING &&
            (status.left > FOREGROUND_ITEMS || status.bytesTotal - status.bytesDone > FOREGROUND_BYTES)

        fun progressData(status: BackupStatus) = workDataOf(
            PROGRESS_PHASE to status.phase.name,
            PROGRESS_DONE to status.done,
            PROGRESS_TOTAL to status.total,
        )
    }
}
