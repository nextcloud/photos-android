/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Starts offline passes (SPEC §7.19). */
interface OfflineScheduler {
    /** A pass for [account] soon, within the network constraints of the settings; one already waiting is kept. */
    fun schedule(account: AccountId)

    /** The library of [account] was synced: ETags may have changed, files may be gone. Runs a pass if it has pins. */
    suspend fun librarySynced(account: AccountId)
}

/**
 * One unique WorkManager job per account ("offline-<id>"): on any network, or only on networks that are not metered
 * with "Download only on Wi-Fi" (default, as iOS). A pass keeps going with pins added while it runs, so a job already
 * waiting or running is kept; a changed Wi-Fi setting replaces it, as its constraints changed.
 */
@Singleton
class WorkManagerOfflineScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val databases: LibraryDatabases,
    private val accounts: AccountRepository,
) : OfflineScheduler {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        // A changed "Download only on Wi-Fi" or quality setting: run again with the new constraints and quality.
        scope.launch {
            settings.settings.map { it.offlineWifiOnly to it.offlineQuality }.distinctUntilChanged().drop(1).collect {
                accounts.accounts.first().forEach { account ->
                    if (databases.get(account.id).offlineDao().pinCount() > 0) {
                        enqueue(account.id, ExistingWorkPolicy.REPLACE)
                    }
                }
            }
        }
    }

    override fun schedule(account: AccountId) {
        scope.launch { enqueue(account, ExistingWorkPolicy.KEEP) }
    }

    override suspend fun librarySynced(account: AccountId) {
        if (databases.get(account).offlineDao().pinCount() > 0) enqueue(account, ExistingWorkPolicy.KEEP)
    }

    private suspend fun enqueue(account: AccountId, policy: ExistingWorkPolicy) {
        val wifiOnly = settings.settings.first().offlineWifiOnly
        val request = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInputData(workDataOf(OfflineSyncWorker.ACCOUNT to account.value))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(account), policy, request)
    }

    companion object {
        /** Every offline job carries it. */
        const val TAG = "offline"
        private const val BACKOFF_SECONDS = 60L

        fun name(account: AccountId) = "offline-${account.value}"
    }
}

/** Cancels the offline job of a removed account; its files go with the account's folder (AccountStorage). */
class OfflineWorkCleanup @Inject constructor(@param:ApplicationContext private val context: Context) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        WorkManager.getInstance(context).cancelUniqueWork(WorkManagerOfflineScheduler.name(accountId))
    }
}

/** Runs one offline pass for the account in its input data (SPEC §7.19); retried with backoff after a failure. */
@HiltWorker
class OfflineSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val sync: OfflineSync,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(ACCOUNT)?.let(::AccountId) ?: return Result.failure()
        val account = accounts.get(id) ?: return Result.success() // removed meanwhile
        return when (sync.run(account)) {
            OfflineOutcome.DONE -> Result.success()
            OfflineOutcome.RETRY -> Result.retry()
        }
    }

    companion object {
        const val ACCOUNT = "account"
    }
}
