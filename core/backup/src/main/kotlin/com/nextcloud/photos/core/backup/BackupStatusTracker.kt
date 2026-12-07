/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** The status of an account's backup as it changes. */
fun interface BackupStatusSource {
    fun status(account: AccountId): Flow<BackupStatus>
}

/**
 * Where the backup of each account stands (SPEC §7.18.5): what the runs of this process reported last, together with
 * the settings and the ledger, for the notification, the Quick Settings tile and Settings › Backup.
 */
@Singleton
class BackupStatusTracker @Inject constructor(
    private val availability: BackupAvailability,
    private val store: BackupSettingsStore,
    private val managed: ManagedConfigurationRepository,
    private val permissions: MediaPermissionSource,
    private val databases: LibraryDatabases,
) : BackupStatusSource {
    private val reported = MutableStateFlow<Map<AccountId, BackupStatus>>(emptyMap())

    /** What the runs reported last, per account. */
    val runs: StateFlow<Map<AccountId, BackupStatus>> = reported.asStateFlow()

    fun report(account: AccountId, status: BackupStatus) = reported.update { it + (account to status) }

    fun forget(account: AccountId) = reported.update { it - account }

    override fun status(account: AccountId): Flow<BackupStatus> = combine(
        availability.enabled,
        store.settings(account),
        managed.configuration.map { it.disableBackup },
        databases.get(account).backupLedgerDao().observeCounts(),
        reported.map { it[account] },
    ) { enabled, settings, managedOff, counts, run ->
        val byState = counts.associate { it.state to it.count }
        BackupStatusRules.resolve(
            enabled = enabled,
            settings = settings,
            managedOff = managedOff,
            canBackUp = permissions.state().canBackUp,
            waiting = WAITING.sumOf { byState[it.name] ?: 0 },
            run = run,
        )
    }.distinctUntilChanged()

    suspend fun current(account: AccountId): BackupStatus = status(account).first()

    private companion object {
        val WAITING = listOf(BackupState.PENDING, BackupState.RECONCILING, BackupState.QUEUED, BackupState.UPLOADING)
    }
}

/** The status of an account's backup from its settings, the ledger and the last run (SPEC §7.18.5, §7.18.6). */
object BackupStatusRules {
    @Suppress("LongParameterList")
    fun resolve(
        enabled: Boolean,
        settings: BackupSettings,
        managedOff: Boolean,
        canBackUp: Boolean,
        waiting: Int,
        run: BackupStatus?,
    ): BackupStatus = when {
        !enabled || !settings.wanted -> BackupStatus(BackupPhase.OFF)

        managedOff -> BackupStatus(BackupPhase.MANAGED_OFF)

        settings.paused -> BackupStatus(BackupPhase.PAUSED, total = waiting)

        !canBackUp -> BackupStatus(BackupPhase.NO_PERMISSION)

        run != null && run.phase.active -> run

        // A stop the user has to see stays until a run goes on.
        run != null && run.phase in STAYING -> run.copy(total = maxOf(run.total, waiting))

        waiting > 0 -> BackupStatus(BackupPhase.WAITING, total = waiting)

        else -> BackupStatus(BackupPhase.UP_TO_DATE, done = run?.done ?: 0, total = run?.total ?: 0)
    }

    private val STAYING = setOf(
        BackupPhase.WAITING_FOR_WIFI,
        BackupPhase.WAITING_FOR_CHARGING,
        BackupPhase.WAITING_FOR_NETWORK,
        BackupPhase.BATTERY_SAVER,
        BackupPhase.DATA_SAVER,
        BackupPhase.QUOTA,
        BackupPhase.LOGIN,
    )
}
