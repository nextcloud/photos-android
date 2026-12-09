/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.labels

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.AccountId
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** How many photos of an account were looked at, of all that can be. */
data class LabelProgress(val labeled: Int, val total: Int)

/** When the on-device recognition (SR-7) runs for an account. */
interface ContentLabelScheduler {
    /** Runs from now on whenever the device is charging and idle; one already scheduled is kept. */
    fun schedule(account: AccountId)

    fun cancel(account: AccountId)
}

/**
 * "Recognize what's in photos" (SR-7, as iOS `ContentLabeling`): off by default; while it is on, every account's
 * cached previews are looked at in the background ([ContentLabelScheduler]); turning it off cancels that and deletes
 * what was recognised, in every account.
 */
@Singleton
class ContentLabeling @Inject constructor(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val databases: LibraryDatabases,
    private val recognizer: ContentRecognizer,
    private val scheduler: ContentLabelScheduler,
) {
    /** This build can recognise (Google Play builds); else Settings does not offer it. */
    val isAvailable: Boolean get() = recognizer.isAvailable

    /** The switch, and that it can run. */
    val enabled: Flow<Boolean> = settings.settings.map { it.recognizeContent && isAvailable }.distinctUntilChanged()

    /** Photos that can be looked at in [account], and how many were (Settings: "Photos looked at"). */
    fun progress(account: AccountId): Flow<LabelProgress> = databases.get(account).contentLabelDao().observeCounts()
        .map { LabelProgress(labeled = it.labeled, total = it.total) }
        .distinctUntilChanged()

    /** The switch in Settings; off deletes what was recognised (off means gone, as iOS). */
    suspend fun setEnabled(enabled: Boolean) {
        settings.setRecognizeContent(enabled)
        if (!enabled) {
            for (account in accounts.accounts.first()) {
                scheduler.cancel(account.id)
                databases.get(account.id).contentLabelDao().deleteAll()
            }
        }
    }

    /** Keeps the background runs in line with the switch and the accounts. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        combine(enabled, accounts.accounts) { on, all -> on to all.map { it.id } }
            .distinctUntilChanged()
            .collect { (on, ids) -> ids.forEach { if (on) scheduler.schedule(it) else scheduler.cancel(it) } }
    }
}

/**
 * One unique periodic WorkManager job per account ("labels-<id>"), as iOS's `BGProcessingTask` that requires external
 * power: it runs only while the device is charging, idle and its battery is not low, and needs no network (only
 * cached previews are looked at). A run that the system stops goes on where it was at the next chance; the period
 * catches the previews that were cached since.
 */
@Singleton
class WorkManagerContentLabelScheduler @Inject constructor(@param:ApplicationContext private val context: Context) :
    ContentLabelScheduler {
    private val workManager get() = WorkManager.getInstance(context)

    override fun schedule(account: AccountId) {
        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresDeviceIdle(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<ContentLabelWorker>(PERIOD_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInputData(workDataOf(ContentLabelWorker.ACCOUNT to account.value))
            .addTag(TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(name(account), ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel(account: AccountId) {
        workManager.cancelUniqueWork(name(account))
    }

    companion object {
        const val TAG = "labels"
        private const val PERIOD_HOURS = 12L

        fun name(account: AccountId) = "labels-${account.value}"
    }
}

/** Cancels the recognition of a removed account; its labels go with the account's database. */
class ContentLabelWorkCleanup @Inject constructor(private val scheduler: ContentLabelScheduler) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) = scheduler.cancel(accountId)
}

/** Runs the recognition for the account in its input data ([ContentLabeler]) until done or stopped by the system. */
@HiltWorker
class ContentLabelWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val labeler: ContentLabeler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(ACCOUNT)?.let(::AccountId) ?: return Result.failure()
        val account = accounts.get(id) ?: return Result.success() // removed meanwhile
        // Turned off meanwhile: nothing more is recognised (the job is being cancelled).
        if (!settings.settings.first().recognizeContent) return Result.success()
        labeler.run(account, shouldContinue = { !isStopped })
        return Result.success()
    }

    companion object {
        const val ACCOUNT = "account"
    }
}
