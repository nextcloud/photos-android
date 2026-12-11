/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import android.content.Context
import android.net.ConnectivityManager
import androidx.core.content.getSystemService
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.AccountId
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Starts the on-device comparison for "Similar shots" (SPEC §7.15). */
interface SimilarScheduler {
    /** A run in the background, while charging on an unmetered network; one already waiting or running is kept. */
    fun schedule(account: AccountId)

    /** A run now, at the user's request ("Compare now"); previews not cached are only loaded on unmetered networks. */
    fun compareNow(account: AccountId)

    /** The progress of the running comparison of [account]; null while none runs. */
    fun running(account: AccountId): Flow<SimilarProgress?>

    /** Stops the comparison of [account] ("Find similar photos" turned off). */
    fun cancel(account: AccountId)
}

/**
 * One unique WorkManager job per account ("similar-<id>"), as iOS `SimilarIndexing` (a `BGProcessingTask` that
 * requires external power): in the background it waits for the charger and an unmetered network (it may load
 * previews that are not cached yet, from the preview endpoint the grid uses) and a battery that is not low. "Compare
 * now" replaces it with a run without those constraints.
 */
@Singleton
class WorkManagerSimilarScheduler @Inject constructor(@param:ApplicationContext private val context: Context) :
    SimilarScheduler {
    private val workManager get() = WorkManager.getInstance(context)

    override fun schedule(account: AccountId) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()
        enqueue(account, constraints, now = false, ExistingWorkPolicy.KEEP)
    }

    override fun compareNow(account: AccountId) {
        enqueue(account, Constraints.NONE, now = true, ExistingWorkPolicy.REPLACE)
    }

    override fun running(account: AccountId): Flow<SimilarProgress?> =
        workManager.getWorkInfosForUniqueWorkFlow(name(account)).map { infos ->
            infos.firstOrNull { it.state == WorkInfo.State.RUNNING }?.let { info ->
                SimilarProgress(
                    info.progress.getInt(SimilarWorker.DONE, 0),
                    info.progress.getInt(SimilarWorker.TOTAL, 0),
                )
            }
        }.distinctUntilChanged()

    override fun cancel(account: AccountId) {
        workManager.cancelUniqueWork(name(account))
    }

    private fun enqueue(account: AccountId, constraints: Constraints, now: Boolean, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SimilarWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(SimilarWorker.ACCOUNT to account.value, SimilarWorker.NOW to now))
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(name(account), policy, request)
    }

    companion object {
        const val TAG = "similar"

        fun name(account: AccountId) = "similar-${account.value}"
    }
}

/** Cancels the comparison of a removed account; its hashes go with the account's database. */
class SimilarWorkCleanup @Inject constructor(@param:ApplicationContext private val context: Context) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerSimilarScheduler.name(accountId))
    }
}

/**
 * Runs one comparison for the account in its input data ([SimilarIndexer]), with its progress; nothing while "Find
 * similar photos" is off.
 */
@HiltWorker
class SimilarWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val indexer: SimilarIndexer,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(ACCOUNT)?.let(::AccountId) ?: return Result.failure()
        if (!settings.settings.first().findSimilar) return Result.success()
        val account = accounts.get(id) ?: return Result.success() // removed meanwhile
        // In the background the job only runs on unmetered networks; asked for now, it checks.
        val metered = applicationContext.getSystemService<ConnectivityManager>()?.isActiveNetworkMetered ?: true
        val fetch = !inputData.getBoolean(NOW, false) || !metered
        indexer.run(account, fetch, shouldContinue = { !isStopped }) { progress ->
            setProgress(workDataOf(DONE to progress.done, TOTAL to progress.total))
        }
        return Result.success()
    }

    companion object {
        const val ACCOUNT = "account"
        const val NOW = "now"
        const val DONE = "done"
        const val TOTAL = "total"
    }
}
