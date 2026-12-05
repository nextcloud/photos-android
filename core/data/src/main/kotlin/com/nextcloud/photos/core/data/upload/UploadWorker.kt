/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.UploadSummary
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkManagerUploadScheduler @Inject constructor(@param:ApplicationContext private val context: Context) :
    UploadScheduler {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            // The user is waiting for these: start at once when the system allows it.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // A run that is about to end may already have looked for new files: the next run follows it.
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val NAME = "uploads"
        const val BACKOFF_SECONDS = 30L
    }
}

/** A delta sync of the library, which finds the new files by their upload time (SPEC §5.3). */
class LibrarySyncRefresher @Inject constructor(private val sync: LibrarySync) : UploadedFilesRefresher {
    override suspend fun refresh(account: Account) {
        sync.sync(account, SyncReason.PERIODIC)
    }
}

/**
 * Sends the manual upload queue (SPEC §7.17) as a foreground service with a progress notification, so it goes on with
 * the app in the background; survives process death (WorkManager runs it again) and retries with backoff.
 */
@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val runner: UploadRunner,
    private val queue: UploadQueue,
    private val notifications: UploadNotifications,
) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(queue.summary.first())

    override suspend fun doWork(): Result = coroutineScope {
        val start = queue.summary.first()
        val shown = launch {
            queue.summary.collectLatest { summary ->
                runCatching { setForeground(foregroundInfo(summary)) }
                    .onFailure { PhotosLog.w(TAG, "Cannot show the upload notification", it) }
                delay(NOTIFY_EVERY_MS)
            }
        }
        val retry = try {
            runner.run()
        } finally {
            shown.cancel()
        }
        notifications.finished(start, queue.summary.first())
        if (retry) Result.retry() else Result.success()
    }

    private fun foregroundInfo(summary: UploadSummary): ForegroundInfo {
        val notification = notifications.progress(summary)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(UploadNotifications.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(UploadNotifications.PROGRESS_ID, notification)
        }
    }

    private companion object {
        const val TAG = "UploadWorker"
        const val NOTIFY_EVERY_MS = 1_000L
    }
}
