/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.trash.TrashRepository
import com.nextcloud.photos.core.data.trash.TrashResult
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What happened, for a message once. */
sealed interface TrashMessage {
    data class Restored(val count: Int) : TrashMessage

    data class Deleted(val count: Int) : TrashMessage

    data object Emptied : TrashMessage

    /** [count] items could not be restored or deleted. */
    data class Failed(val count: Int) : TrashMessage
}

/** A confirmation the screen shows before deleting for good. */
sealed interface TrashConfirmation {
    data class Delete(val items: List<TrashedItem>) : TrashConfirmation

    data object Empty : TrashConfirmation
}

data class RecentlyDeletedUiState(
    val account: Account? = null,
    val items: List<TrashedItem> = emptyList(),
    /** False until the trash bin was read once (a skeleton instead of the empty state). */
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** Reading the trash bin failed and nothing was read before. */
    val failure: NetworkFailure? = null,
    val online: Boolean = true,
    /** Selected items by their name in the trash bin. */
    val selection: Set<String> = emptySet(),
    /** A restore or delete is running. */
    val busy: Boolean = false,
    val confirmation: TrashConfirmation? = null,
    val message: TrashMessage? = null,
) {
    val selectedItems: List<TrashedItem> get() = items.filter { it.trashName in selection }
}

/**
 * Recently deleted (SPEC §7.14, as iOS §7.14): the photos and videos in the server's trash bin, newest deletion
 * first; restore and delete for good one or a selection, and empty the trash bin, both after a confirmation.
 */
@HiltViewModel
class RecentlyDeletedViewModel @Inject constructor(
    accounts: AccountRepository,
    private val trash: TrashRepository,
    network: NetworkMonitor,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val ui = MutableStateFlow(RecentlyDeletedUiState())

    val state: StateFlow<RecentlyDeletedUiState> = combine(ui, account, network.online) { ui, account, online ->
        ui.copy(account = account, online = online)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RecentlyDeletedUiState())

    /** Reads the trash bin; called when the screen is unlocked and on pull to refresh. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val account = account.first() ?: return
        ui.update { it.copy(refreshing = true) }
        val result = runCatching { trash.list(account) }
        result.exceptionOrNull()?.let { PhotosLog.w(TAG, "Reading the trash bin failed", it) }
        ui.update { state ->
            result.fold(
                onSuccess = { items ->
                    val names = items.map { it.trashName }.toSet()
                    state.copy(
                        items = items,
                        loaded = true,
                        refreshing = false,
                        failure = null,
                        selection = state.selection.intersect(names),
                    )
                },
                onFailure = { error ->
                    state.copy(
                        loaded = true,
                        refreshing = false,
                        failure = (error as? NetworkException)?.failure ?: NetworkFailure.OTHER,
                    )
                },
            )
        }
    }

    fun setSelection(names: Set<String>) = ui.update { it.copy(selection = names) }

    fun toggle(item: TrashedItem) = ui.update {
        val name = item.trashName
        it.copy(selection = if (name in it.selection) it.selection - name else it.selection + name)
    }

    fun restore(items: List<TrashedItem>) = run(items) { account -> trash.restore(account, items) }
        .also { ui.update { it.copy(selection = emptySet()) } }

    /** Asks before [items] are deleted for good. */
    fun requestDelete(items: List<TrashedItem>) {
        if (items.isNotEmpty()) ui.update { it.copy(confirmation = TrashConfirmation.Delete(items)) }
    }

    fun requestEmpty() = ui.update { it.copy(confirmation = TrashConfirmation.Empty) }

    fun dismissConfirmation() = ui.update { it.copy(confirmation = null) }

    /** Does what the confirmation asked. */
    fun confirm() {
        val confirmation = ui.value.confirmation ?: return
        ui.update { it.copy(confirmation = null, selection = emptySet()) }
        when (confirmation) {
            is TrashConfirmation.Delete -> run(confirmation.items, deleted = true) { account ->
                trash.deletePermanently(account, confirmation.items)
            }

            TrashConfirmation.Empty -> viewModelScope.launch {
                val account = account.first() ?: return@launch
                ui.update { it.copy(busy = true) }
                val result = runCatching { trash.empty(account) }
                result.exceptionOrNull()?.let { PhotosLog.w(TAG, "Emptying the trash bin failed", it) }
                ui.update {
                    it.copy(
                        busy = false,
                        message = if (result.isSuccess) TrashMessage.Emptied else TrashMessage.Failed(it.items.size),
                    )
                }
                load()
            }
        }
    }

    fun messageShown() = ui.update { it.copy(message = null) }

    private fun run(items: List<TrashedItem>, deleted: Boolean = false, action: suspend (Account) -> TrashResult) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val account = account.first() ?: return@launch
            ui.update { it.copy(busy = true) }
            val result = action(account)
            // Gone from the list at once; the reading afterwards confirms it.
            ui.update { state ->
                state.copy(
                    busy = false,
                    items = state.items.filterNot { it.trashName in result.done },
                    message = when {
                        result.failed.isNotEmpty() -> TrashMessage.Failed(result.failed.size)
                        deleted -> TrashMessage.Deleted(result.done.size)
                        else -> TrashMessage.Restored(result.done.size)
                    },
                )
            }
            load()
        }
    }

    private companion object {
        const val TAG = "RecentlyDeleted"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
