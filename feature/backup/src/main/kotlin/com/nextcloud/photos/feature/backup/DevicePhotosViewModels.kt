/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupLedgerReader
import com.nextcloud.photos.core.backup.DeviceMediaRemover
import com.nextcloud.photos.core.backup.FreeUpService
import com.nextcloud.photos.core.backup.NotBackedUpSource
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * @param canBackUp backup is on, so "Back up now" can run
 */
data class NotBackedUpState(
    val loaded: Boolean = false,
    val items: List<BackupLedgerItem> = emptyList(),
    val canBackUp: Boolean = false,
)

/** "Not backed up yet" of the backup screen (SPEC §7.18.6): the ledger's files that are not on the server. */
@HiltViewModel
class NotBackedUpViewModel @Inject constructor(
    private val accounts: AccountRepository,
    source: NotBackedUpSource,
    private val commands: BackupCommands,
) : ViewModel() {
    private val account: Flow<AccountId?> = accounts.currentAccount.map { it?.id }

    val state: StateFlow<NotBackedUpState> = account
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else source.all(id) }
        .map { NotBackedUpState(loaded = true, items = it, canBackUp = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NotBackedUpState())

    /** Backs up all of them now; the newest go first, as they are shown. */
    fun backUpNow() {
        viewModelScope.launch { account.first()?.let { commands.backUpNow(it) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** A device photo as the viewer shows it (SPEC §7.18.7): its ledger row while it has one. */
data class DevicePhotoState(val loaded: Boolean = false, val item: BackupLedgerItem? = null)

/**
 * A device photo opened from the Library or "Not backed up yet" (SPEC §7.18.7): where it stands with its backup, and
 * "Back up now" for it alone.
 */
@HiltViewModel
class DevicePhotoViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val ledger: BackupLedgerReader,
    private val commands: BackupCommands,
    private val freeUp: FreeUpService,
    /** "Delete from this phone": the system's removal, which the screen drives. */
    val remover: DeviceMediaRemover,
) : ViewModel() {
    private val mediaStoreId = MutableStateFlow<Long?>(null)

    val state: StateFlow<DevicePhotoState> = combine(accounts.currentAccount, mediaStoreId) { account, id ->
        account?.id to id
    }.flatMapLatest { (account, id) ->
        if (account == null || id == null) flowOf(null) else ledger.item(account, id)
    }
        .map { DevicePhotoState(loaded = true, item = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DevicePhotoState())

    fun show(id: Long) {
        mediaStoreId.value = id
    }

    fun backUpNow() {
        val id = mediaStoreId.value ?: return
        viewModelScope.launch { accounts.currentAccount.first()?.let { commands.backUp(it.id, listOf(id)) } }
    }

    /**
     * The system's confirmation for "Delete from this phone" is over: if the file left the device, its ledger row
     * follows (a row on the server stays, not on the device; any other goes), and the viewer closes.
     */
    fun deleteFinished() {
        val item = state.value.item ?: return
        viewModelScope.launch {
            accounts.currentAccount.first()?.let { freeUp.removed(it.id, listOf(item)) }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
