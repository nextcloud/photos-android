/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The backup runs as WorkManager work (SPEC §7.18.5): unique work per account, so one account backs up while another
 * is shown, with the constraints of the account's settings: a network (unmetered when photos and videos are "Wi-Fi
 * only"), battery not low, and charging when chosen. A run that left "Wi-Fi only" files behind on a metered network
 * appends a run that waits for an unmetered one.
 */
@Singleton
class BackupScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: BackupSettingsStore,
) {
    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    /** A run soon (a MediaStore change, a pass, the app started); one that waits or runs already is kept. */
    suspend fun schedule(account: AccountId) {
        workManager.enqueueUniqueWork(name(account), ExistingWorkPolicy.KEEP, request(account, store.current(account)))
    }

    /** "Back up now": a run that the user asked for replaces the waiting or running one (its upload resumes). */
    suspend fun runNow(account: AccountId) {
        workManager.enqueueUniqueWork(
            name(account),
            ExistingWorkPolicy.REPLACE,
            request(account, store.current(account), manual = true),
        )
    }

    /**
     * The settings changed: a run that waits gets the new constraints; a running one goes on (it reads the settings
     * per file).
     */
    suspend fun reschedule(account: AccountId) {
        val running = withContext(Dispatchers.IO) {
            workManager.getWorkInfosForUniqueWork(name(account)).get().any { it.state == WorkInfo.State.RUNNING }
        }
        val policy = if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE
        workManager.enqueueUniqueWork(name(account), policy, request(account, store.current(account)))
    }

    /** After a run that left "Wi-Fi only" files: the next one waits for an unmetered network. */
    fun waitForUnmetered(account: AccountId) {
        val request = builder(account, manual = false)
            .setConstraints(constraints(NetworkType.UNMETERED, charging = false))
            .build()
        workManager.enqueueUniqueWork(name(account), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancel(account: AccountId) {
        workManager.cancelUniqueWork(name(account))
    }

    /** Every run of every account (the engine or MDM turned backup off). */
    fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG)
    }

    private fun request(account: AccountId, settings: BackupSettings, manual: Boolean = false): OneTimeWorkRequest =
        builder(account, manual).setConstraints(constraints(settings)).build()

    private fun builder(account: AccountId, manual: Boolean) = OneTimeWorkRequestBuilder<BackupRunWorker>()
        .setInputData(workDataOf(BackupRunWorker.ACCOUNT to account.value, BackupRunWorker.MANUAL to manual))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
        .addTag(TAG)

    companion object {
        /** Every backup run carries it. */
        const val TAG = "backup-run"
        private const val BACKOFF_SECONDS = 30L

        fun name(account: AccountId) = "backup-run-${account.value}"

        /** The constraints of a run (SPEC §7.18.5): network type, battery not low, and optional charging. */
        fun constraints(settings: BackupSettings): Constraints = constraints(
            if (settings.allOverWifi()) NetworkType.UNMETERED else NetworkType.CONNECTED,
            settings.chargingOnly,
        )

        private fun constraints(network: NetworkType, charging: Boolean) = Constraints.Builder()
            .setRequiredNetworkType(network)
            .setRequiresBatteryNotLow(true)
            .setRequiresCharging(charging)
            .build()
    }
}
