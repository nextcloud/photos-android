/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupEngine
import com.nextcloud.photos.core.backup.BackupLedgerReader
import com.nextcloud.photos.core.backup.BackupNextCheck
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.backup.FreeUpEstimator
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.FreeUpEstimate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * How many files of the device are where (SPEC §7.18.6), from the ledger.
 *
 * @param backedUp uploaded by this app
 * @param onServer found on the server already (the Files app, an earlier upload, §7.18.4)
 * @param waiting not on the server yet: waiting, being looked for or uploaded
 * @param skipped left out by choice ("Back up existing photos" off)
 */
data class BackupCounts(
    val backedUp: Int = 0,
    val onServer: Int = 0,
    val waiting: Int = 0,
    val failed: Int = 0,
    val skipped: Int = 0,
) {
    /** On the device and not on the server: what "Not backed up yet" shows. */
    val notBackedUp: Int get() = waiting + failed

    val total: Int get() = backedUp + onServer + waiting + failed + skipped

    companion object {
        private val WAITING =
            setOf(BackupState.PENDING, BackupState.RECONCILING, BackupState.QUEUED, BackupState.UPLOADING)

        fun of(byState: Map<BackupState, Int>) = BackupCounts(
            backedUp = byState[BackupState.UPLOADED] ?: 0,
            onServer = byState[BackupState.MATCHED] ?: 0,
            waiting = WAITING.sumOf { byState[it] ?: 0 },
            failed = byState[BackupState.FAILED] ?: 0,
            skipped = byState[BackupState.SKIPPED] ?: 0,
        )
    }
}

/** A backed-up folder of the backup screen, with its server folder and counts. */
data class FolderSummary(val key: String, val name: String, val remotePath: String, val counts: BackupCounts)

data class BackupOverviewState(
    val loaded: Boolean = false,
    val settings: BackupSettings = BackupSettings(),
    /** Whether backup runs at all ([BackupEngine.AVAILABLE], or the developer switch of debuggable builds). */
    val engineAvailable: Boolean = BackupEngine.AVAILABLE,
    val managedOff: Boolean = false,
    val permission: MediaPermissionState = MediaPermissionState(MediaAccess.NONE, location = false),
    val status: BackupStatus? = null,
    val counts: BackupCounts = BackupCounts(),
    val failed: List<BackupLedgerItem> = emptyList(),
    val folders: List<FolderSummary> = emptyList(),
    /** When the last run went through (epoch milliseconds). */
    val lastRun: Long? = null,
    /** When the backup looks for new photos next by itself. */
    val nextCheck: Long? = null,
    /** Now, for the relative times ("5 minutes ago"); fixed in screenshot tests. */
    val now: Long = 0L,
    /** What "Free up space" (SPEC §7.18.8) would offer, from the ledger alone; null while it cannot run. */
    val freeUp: FreeUpEstimate? = null,
) {
    /** Backup is on for this account and can run. */
    val on: Boolean get() = engineAvailable && settings.wanted && !managedOff
}

/**
 * The backup screen (SPEC §7.18.6, as iOS §7.18.7): where the backup of the current account stands, its counts from
 * the ledger, the failed files with their reasons, and the folders with their server folders; "Back up now",
 * pause and resume.
 */
@HiltViewModel
@Suppress("LongParameterList") // the sources of the screen
class BackupOverviewViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val store: BackupSettingsStore,
    private val ledger: BackupLedgerReader,
    private val permissions: MediaPermissionSource,
    availability: BackupAvailability,
    managed: ManagedConfigurationRepository,
    statuses: BackupStatusSource,
    nextCheck: BackupNextCheck,
    private val commands: BackupCommands,
    private val estimator: FreeUpEstimator,
) : ViewModel() {
    private val permission = MutableStateFlow(permissions.state())
    private val now = MutableStateFlow(System.currentTimeMillis())

    private val account: Flow<AccountId?> = accounts.currentAccount.map { it?.id }

    private val ledgerState = account.flatMapLatest { id ->
        if (id == null) {
            flowOf(LedgerState())
        } else {
            combine(
                ledger.counts(id),
                ledger.failed(id),
                ledger.folderCounts(id),
                store.lastRun(id),
            ) { counts, failed, folders, lastRun -> LedgerState(counts, failed, folders, lastRun) }
        }
    }

    private val settings = account.flatMapLatest { id ->
        if (id ==
            null
        ) {
            flowOf(BackupSettings())
        } else {
            store.settings(id)
        }
    }

    /** The estimate again whenever the ledger's counts, the keep options or the access change. */
    private val freeUp: Flow<FreeUpEstimate?> = combine(
        account,
        availability.enabled,
        managed.configuration.map { it.disableBackup },
        permission.map { it.access == MediaAccess.FULL },
    ) { id, enabled, managedOff, full -> id.takeIf { enabled && !managedOff && full } }
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                combine(ledger.counts(id), store.freeUpOptions) { _, options -> options }
                    .mapLatest { options -> estimator.estimate(id, options) }
            }
        }
        .distinctUntilChanged()

    private val status = combine(account, availability.enabled) { id, enabled -> id.takeIf { enabled } }
        .flatMapLatest { id -> if (id == null) flowOf(null) else statuses.status(id) }

    val state: StateFlow<BackupOverviewState> = combine(
        combine(settings, availability.enabled, managed.configuration.map { it.disableBackup }) { a, b, c ->
            Triple(a, b, c)
        },
        status,
        ledgerState,
        combine(permission, nextCheck.nextCheck(), now) { p, next, now -> Triple(p, next, now) },
        freeUp,
    ) { (settings, enabled, managedOff), status, ledger, (permission, next, now), freeUp ->
        BackupOverviewState(
            loaded = true,
            settings = settings,
            engineAvailable = enabled,
            managedOff = managedOff,
            permission = permission,
            status = status,
            counts = BackupCounts.of(ledger.counts),
            failed = ledger.failed,
            folders = folders(settings, ledger.folders),
            lastRun = ledger.lastRun,
            nextCheck = next,
            now = now,
            freeUp = freeUp,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), BackupOverviewState())

    /** When the screen shows again: the permission may have changed in the system settings, the times moved on. */
    fun refresh() {
        permission.value = permissions.state()
        now.value = System.currentTimeMillis()
    }

    fun backUpNow() = command { commands.backUpNow(it) }

    fun pause() = command { commands.pause(it) }

    fun resume() = command { commands.resume(it) }

    /** "Retry" on one failed file. */
    fun retry(mediaStoreId: Long) = command { commands.backUp(it, listOf(mediaStoreId)) }

    /** Turns backup on from the screen (it shows what is missing while off). */
    fun turnOn() = command { account -> store.update(account) { it.copy(wanted = true, setUp = true) } }

    private fun command(block: suspend (AccountId) -> Unit) {
        viewModelScope.launch { account.first()?.let { block(it) } }
    }

    private data class LedgerState(
        val counts: Map<BackupState, Int> = emptyMap(),
        val failed: List<BackupLedgerItem> = emptyList(),
        val folders: Map<String, Map<BackupState, Int>> = emptyMap(),
        val lastRun: Long? = null,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** The folders that are on, and any folder the ledger still has files of. */
        fun folders(settings: BackupSettings, counts: Map<String, Map<BackupState, Int>>): List<FolderSummary> {
            val on = settings.folders.filter { it.enabled }
            val known = on.map { folder ->
                FolderSummary(
                    key = folderKey(folder.volume, folder.relativePath),
                    name = folder.name,
                    remotePath = folder.remotePath,
                    counts = BackupCounts.of(counts[folder.relativePath].orEmpty()),
                )
            }
            val others = counts.filterKeys { path -> on.none { it.relativePath.equals(path, ignoreCase = true) } }
                .map { (path, byState) ->
                    FolderSummary(
                        key = "",
                        name = path.trimEnd('/').substringAfterLast('/'),
                        remotePath = "",
                        counts = BackupCounts.of(byState),
                    )
                }
                .filter { it.counts.total > 0 }
            return (known + others).sortedBy { it.name.lowercase() }
        }
    }
}
