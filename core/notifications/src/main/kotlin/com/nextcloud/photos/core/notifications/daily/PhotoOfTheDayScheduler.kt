/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.daily

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.domain.extras.PhotoOfTheDay
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plans the next photo of the day (SPEC §8, as iOS §15.8.4): one WorkManager job at the chosen time today, else
 * tomorrow; it posts the notification and plans the next one. Nothing is planned while the setting is off.
 */
@Singleton
class PhotoOfTheDayScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: PhotoOfTheDaySettings,
    private val clock: Clock,
) {
    /** Plans the next one again: the setting or its time changed. */
    suspend fun reschedule() = plan(ExistingWorkPolicy.REPLACE)

    /**
     * App start: plans one when none is waiting (a job is kept, as the app may have been started to run it). Settings
     * that are off cancel what is waiting.
     */
    suspend fun ensureScheduled() = plan(ExistingWorkPolicy.KEEP)

    /** From the job itself: the next one waits until this one has finished. */
    internal suspend fun scheduleNext() = plan(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private suspend fun plan(policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        val config = settings.config.first()
        if (!config.enabled) {
            workManager.cancelUniqueWork(WORK)
            return
        }
        val now = clock.instant().atZone(ZoneId.systemDefault())
        val fire = PhotoOfTheDay.nextFire(now.toLocalDateTime(), config.minutes).atZone(now.zone)
        val delay = Duration.between(now, fire).toMillis()
        val request = OneTimeWorkRequestBuilder<PhotoOfTheDayWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK, policy, request)
    }

    private companion object {
        const val WORK = "photo-of-the-day"
    }
}

/** Posts the photo of the day, then plans tomorrow's. */
@HiltWorker
class PhotoOfTheDayWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val notifier: PhotoOfTheDayNotifier,
    private val scheduler: PhotoOfTheDayScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            notifier.post()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "No photo of the day", e)
        }
        scheduler.scheduleNext()
        return Result.success()
    }

    private companion object {
        const val TAG = "PhotoOfTheDay"
    }
}
