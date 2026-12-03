/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules the outbox worker; one unique job, replaced by the next schedule. */
fun interface OutboxScheduler {
    fun schedule(delayMillis: Long)
}

@Singleton
class WorkManagerOutboxScheduler @Inject constructor(@param:ApplicationContext private val context: Context) :
    OutboxScheduler {
    override fun schedule(delayMillis: Long) {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val NAME = "outbox"
    }
}

/** Sends queued writes of all accounts (SPEC §4.4) and schedules itself for the next due operation. */
@HiltWorker
class OutboxWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val outbox: Outbox,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val next = accounts.accounts.first().mapNotNull { account ->
            runCatching { outbox.run(account) }.getOrNull()
        }.minOrNull()
        if (next != null) scheduler.schedule((next - clock.millis()).coerceAtLeast(0))
        return Result.success()
    }
}
