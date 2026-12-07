/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import androidx.work.WorkManager
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the backup work in line with the app's state (SPEC §7.18.5), from the app's start on: while the engine runs
 * ([BackupAvailability]) and MDM allows it (`disableBackup`, §5.1), the ledger's passes are scheduled (MediaStore
 * changes, every 6 hours), the tiles exist, and each account with backup on and not paused gets its runs; a change of
 * its settings gives the waiting run new constraints. When the engine goes off or MDM turns backup off, all backup work
 * is cancelled at once.
 */
@Singleton
class BackupCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val availability: BackupAvailability,
    private val managed: ManagedConfigurationRepository,
    private val accounts: AccountRepository,
    private val store: BackupSettingsStore,
    private val scheduler: BackupScheduler,
    private val tiles: BackupTiles,
) {
    private val known = HashMap<AccountId, BackupSettings>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                availability.enabled.distinctUntilChanged(),
                managed.configuration.map { it.disableBackup }.distinctUntilChanged(),
            ) { enabled, managedOff -> enabled to managedOff }
                .collectLatest { (enabled, managedOff) ->
                    runCatching { tiles.setEnabled(enabled) }
                        .onFailure { PhotosLog.w(TAG, "Tiles not switched", it) }
                    val workManager = WorkManager.getInstance(context)
                    if (!enabled || managedOff) {
                        known.clear()
                        scheduler.cancelAll()
                        BackupScanWorker.cancel(workManager)
                        return@collectLatest
                    }
                    BackupScanWorker.schedule(workManager, available = true)
                    settingsOfAllAccounts().collect { all ->
                        all.forEach { (account, settings) -> changed(account, settings) }
                    }
                }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun settingsOfAllAccounts(): Flow<List<Pair<AccountId, BackupSettings>>> =
        accounts.accounts.map { list -> list.map { it.id } }.distinctUntilChanged().flatMapLatest { ids ->
            val flows = ids.map { id -> store.settings(id).map { id to it } }
            if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() }
        }

    private suspend fun changed(account: AccountId, settings: BackupSettings) {
        val before = known.put(account, settings)
        if (before == settings) return
        val on = settings.wanted && !settings.paused
        when {
            !on -> scheduler.cancel(account)
            before == null || !(before.wanted && !before.paused) -> scheduler.schedule(account)
            before.runsDifferently(settings) -> scheduler.reschedule(account)
        }
    }

    /** A change that the waiting run's constraints or its pass depend on. */
    private fun BackupSettings.runsDifferently(other: BackupSettings) = copy(setUp = other.setUp) != other

    private companion object {
        const val TAG = "BackupCoordinator"
    }
}

/** Removing an account stops its backup at once (SPEC §4.3); its ledger goes with the library database. */
class BackupRunCleanup @Inject constructor(
    private val scheduler: BackupScheduler,
    private val notifications: BackupNotifications,
    private val tracker: BackupStatusTracker,
) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        scheduler.cancel(accountId)
        notifications.clear(accountId)
        tracker.forget(accountId)
    }
}
