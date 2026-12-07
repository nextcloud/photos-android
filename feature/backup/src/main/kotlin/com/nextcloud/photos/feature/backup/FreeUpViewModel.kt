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
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.DeviceMediaRemover
import com.nextcloud.photos.core.backup.FreeUpService
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.FreeUpCandidate
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.FreeUpPlan
import com.nextcloud.photos.core.model.FreeUpProgress
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.NetworkException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where the free-up screen stands. */
enum class FreeUpPhase {
    LOADING,

    /** Free up space cannot run now ([FreeUpState.unavailable]). */
    UNAVAILABLE,

    /** The ledger, MediaStore and the server's listing are being compared. */
    CHECKING,

    /** The plan is there: the photos that may go and those that stay. */
    READY,

    /** The server could not be asked. */
    FAILED,

    /** The chosen photos are checked once more, with their checksums. */
    RECHECKING,

    /** The system asks the user ([FreeUpState.removal]). */
    REMOVING,

    DONE,
}

/** Why free up space cannot run. */
enum class FreeUpUnavailable {
    /** Backup does not run (a later version, or the developer switch is off): there is nothing backed up to trust. */
    BACKUP_OFF,

    /** The administrator turned backup off. */
    MANAGED_OFF,

    /** Only some photos may be read ("Select photos"): the counts would mislead, as iOS. */
    PARTIAL_ACCESS,

    NO_ACCESS,
}

/**
 * What a removal did.
 *
 * @param removed files that left the device (to the trash on Android 11+)
 * @param changed chosen files that stayed because the last check found them changed, not on the server or not
 *   matching its checksum
 */
data class FreeUpResult(val removed: Int, val bytes: Long, val changed: Int)

/**
 * @param kept the candidates (MediaStore ids) the user keeps on the device in the review
 * @param removal the files the system is asked to remove now (in [FreeUpPhase.REMOVING]); [removalRequest] counts
 *   the requests, so the screen asks once per request
 * @param trash removed files go to the system's trash (Android 11+) instead of being deleted
 */
data class FreeUpState(
    val phase: FreeUpPhase = FreeUpPhase.LOADING,
    val unavailable: FreeUpUnavailable? = null,
    val options: FreeUpOptions = FreeUpOptions(),
    val plan: FreeUpPlan = FreeUpPlan(),
    val kept: Set<Long> = emptySet(),
    val progress: FreeUpProgress? = null,
    val result: FreeUpResult? = null,
    val removal: List<BackupLedgerItem> = emptyList(),
    val removalRequest: Int = 0,
    val trash: Boolean = true,
) {
    /** The candidates the user lets go. */
    val selected: List<FreeUpCandidate> get() = plan.candidates.filter { it.mediaStoreId !in kept }

    val selectedBytes: Long get() = selected.sumOf { it.bytes }
}

/**
 * Free up space on this device (SPEC §7.18.8, as iOS §22.1): the photos and videos that are safely on the server, what
 * stays and why, the user's review, the second check with checksums right before the removal, and the system's own
 * confirmation. Nothing is removed on the server.
 */
@HiltViewModel
@Suppress("LongParameterList", "TooManyFunctions") // the sources and the steps of the screen
class FreeUpViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val store: BackupSettingsStore,
    private val availability: BackupAvailability,
    private val managed: ManagedConfigurationRepository,
    private val permissions: MediaPermissionSource,
    private val freeUp: FreeUpService,
    /** The system's removal; the screen drives it. */
    val remover: DeviceMediaRemover,
) : ViewModel() {
    private val _state = MutableStateFlow(FreeUpState(trash = remover.trash))
    val state: StateFlow<FreeUpState> = _state.asStateFlow()

    private var job: Job? = null

    init {
        check()
    }

    /** Checks (again): on opening, after an option changed, and on "Try again". */
    fun check() {
        job?.cancel()
        job = viewModelScope.launch {
            val options = store.freeUpOptions.first()
            _state.update { it.copy(options = options) }
            val account = accounts.currentAccount.first()
            val unavailable = unavailable(account)
            if (account == null || unavailable != null) {
                _state.update {
                    it.copy(phase = FreeUpPhase.UNAVAILABLE, unavailable = unavailable, plan = FreeUpPlan())
                }
                return@launch
            }
            _state.update { it.copy(phase = FreeUpPhase.CHECKING, unavailable = null, progress = null, result = null) }
            try {
                val plan = freeUp.plan(account, options) { progress -> _state.update { it.copy(progress = progress) } }
                _state.update { state ->
                    val ids = plan.candidates.map { it.mediaStoreId }.toSet()
                    state.copy(phase = FreeUpPhase.READY, plan = plan, kept = state.kept intersect ids, progress = null)
                }
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Free up space: server not reachable", e)
                _state.update { it.copy(phase = FreeUpPhase.FAILED, progress = null) }
            }
        }
    }

    fun setOptions(options: FreeUpOptions) {
        viewModelScope.launch {
            store.setFreeUpOptions(options)
            check()
        }
    }

    /** A tap in the review: the photo stays on the device, or goes again. */
    fun toggle(mediaStoreId: Long) = _state.update {
        it.copy(kept = if (mediaStoreId in it.kept) it.kept - mediaStoreId else it.kept + mediaStoreId)
    }

    fun selectAll() = _state.update { it.copy(kept = emptySet()) }

    fun deselectAll() = _state.update { state ->
        state.copy(kept = state.plan.candidates.map { it.mediaStoreId }.toSet())
    }

    /**
     * "Free up" after the app's own confirmation: the chosen photos are checked once more (options, ledger, MediaStore,
     * the server's listing and checksums), and only those that pass go to the system's confirmation.
     */
    fun freeUp() {
        val chosen = _state.value.selected
        if (_state.value.phase != FreeUpPhase.READY || chosen.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            val account = accounts.currentAccount.first()
            if (account == null || unavailable(account) != null) {
                check()
                return@launch
            }
            _state.update { it.copy(phase = FreeUpPhase.RECHECKING, progress = null) }
            try {
                val plan = freeUp.recheck(account, chosen.map { it.mediaStoreId }, _state.value.options) { progress ->
                    _state.update { it.copy(progress = progress) }
                }
                val passed = plan.candidates
                if (passed.isEmpty()) {
                    _state.update { done(it, FreeUpResult(0, 0, chosen.size)) }
                } else {
                    _state.update {
                        it.copy(
                            phase = FreeUpPhase.REMOVING,
                            removal = passed.map { candidate -> candidate.item },
                            removalRequest = it.removalRequest + 1,
                            progress = null,
                            result = FreeUpResult(0, 0, chosen.size - passed.size),
                        )
                    }
                }
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Free up space: server not reachable for the last check", e)
                _state.update { it.copy(phase = FreeUpPhase.FAILED, progress = null) }
            }
        }
    }

    /** The system's confirmation is over (allowed, declined, or partly): what left the device is recorded. */
    fun removalFinished() {
        val items = _state.value.removal
        if (_state.value.phase != FreeUpPhase.REMOVING) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val removal = freeUp.removed(account.id, items)
            val changed = _state.value.result?.changed ?: 0
            _state.update { done(it, FreeUpResult(removal.count, removal.bytes, changed)) }
        }
    }

    private fun done(state: FreeUpState, result: FreeUpResult) = state.copy(
        phase = FreeUpPhase.DONE,
        result = result,
        removal = emptyList(),
        progress = null,
        kept = emptySet(),
    )

    private suspend fun unavailable(account: Account?): FreeUpUnavailable? = when {
        account == null || account.isDemo || !availability.enabled.first() -> FreeUpUnavailable.BACKUP_OFF

        managed.current().disableBackup -> FreeUpUnavailable.MANAGED_OFF

        else -> when (permissions.state().access) {
            MediaAccess.FULL -> null
            MediaAccess.PARTIAL -> FreeUpUnavailable.PARTIAL_ACCESS
            MediaAccess.NONE -> FreeUpUnavailable.NO_ACCESS
        }
    }

    private companion object {
        const val TAG = "FreeUp"
    }
}
