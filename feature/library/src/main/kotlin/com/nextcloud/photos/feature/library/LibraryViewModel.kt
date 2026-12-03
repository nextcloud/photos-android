/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.feature.library.grid.groupingFor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class LibraryUiState(
    val account: Account? = null,
    val filter: TimelineFilter = TimelineFilter.ALL,
    val columns: Int = DEFAULT_COLUMNS,
    val items: List<GridItem> = emptyList(),
    /** False until the first result from the index arrived (skeleton instead of the empty state). */
    val loaded: Boolean = false,
    val sync: SyncStatus = SyncStatus(),
    val selection: Set<Long> = emptySet(),
    /** The last delete, while its Undo snackbar shows. */
    val deleted: DeletedNotice? = null,
) {
    val photoCount: Int get() = items.count { it is GridItem.Photo }

    companion object {
        const val DEFAULT_COLUMNS = 4
    }
}

/** "N items deleted" with Undo (SPEC §7.3). */
data class DeletedNotice(val count: Int, val pending: PendingDelete)

/** The Library tab: timeline with filters (TL-1), sections (TL-2) and pull to refresh with sync status (TL-5). */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val sync: LibrarySync,
    private val outbox: Outbox,
    settings: SettingsRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val deleted = MutableStateFlow<DeletedNotice?>(null)

    private val filter = MutableStateFlow(savedState[KEY_FILTER] ?: TimelineFilter.ALL)
    private val columns = MutableStateFlow(savedState[KEY_COLUMNS] ?: LibraryUiState.DEFAULT_COLUMNS)
    private val account = accounts.currentAccount

    private val stackSimilar = settings.settings.map { it.stackSimilar }.distinctUntilChanged()

    private val items = combine(account, filter, columns, stackSimilar) { account, filter, columns, stack ->
        Query(account, filter, columns, stack)
    }
        .flatMapLatest { query ->
            val account = query.account
            val columns = query.columns
            if (account == null) {
                flowOf(null)
            } else {
                library.timeline(account.id, query.filter, query.stack).map { entries ->
                    TimelineSections.flatten(
                        TimelineSections.group(entries, groupingFor(columns), ZoneId.systemDefault()),
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)

    private val syncStatus = account.flatMapLatest { if (it == null) flowOf(SyncStatus()) else sync.status(it.id) }

    val state: StateFlow<LibraryUiState> = combine(account, filter, columns, items, syncStatus) {
            account,
            filter,
            columns,
            items,
            status,
        ->
        LibraryUiState(account, filter, columns, items.orEmpty(), loaded = items != null, sync = status)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LibraryUiState())

    init {
        // Sync at launch and when the account changes (iOS §5.4.4).
        viewModelScope.launch {
            account.filterNotNull().distinctUntilChangedBy { it.id }.collect { sync.sync(it, SyncReason.LAUNCH) }
        }
    }

    fun setFilter(value: TimelineFilter) {
        savedState[KEY_FILTER] = value
        filter.value = value
    }

    fun setColumns(value: Int) {
        savedState[KEY_COLUMNS] = value
        columns.value = value
    }

    fun setSelection(ids: Set<Long>) {
        selection.value = ids
    }

    fun clearSelection() = setSelection(emptySet())

    /** Favourite the selection; if all are favourites already, remove them from favourites. */
    fun toggleFavoriteSelection() {
        val current = state.value
        val account = current.account ?: return
        val selected = current.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in current.selection }
        val favorite = !selected.all { it.entry.favorite }
        // Actions on a stack apply to all its copies (TL-6).
        viewModelScope.launch { outbox.setFavorite(account.id, selected.flatMap { it.entry.allFileIds }, favorite) }
        clearSelection()
    }

    /** The selected files, stacks with all their copies (TL-6). */
    fun selectedFileIds(): List<Long> = state.value.let { current ->
        current.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in current.selection }
            .flatMap { it.entry.allFileIds }
    }

    /** How many files a delete of the selection removes; more than selected when stacks are selected (TL-6). */
    fun selectionFileCount(): Int = state.value.let { current ->
        current.items.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in current.selection }
            .sumOf { it.entry.allFileIds.size }
    }

    /** Moves the selection to the server's trash, with Undo (SPEC §2 Deleting). */
    fun deleteSelection() {
        val current = state.value
        val account = current.account ?: return
        val ids = current.items.filterIsInstance<GridItem.Photo>()
            .filter { it.entry.fileId in current.selection }
            .flatMap { it.entry.allFileIds }
        clearSelection()
        viewModelScope.launch {
            val pending = outbox.delete(account.id, ids)
            deleted.value = DeletedNotice(ids.size, pending)
        }
    }

    fun undoDelete() {
        val notice = deleted.value ?: return
        deleted.value = null
        viewModelScope.launch { outbox.undo(notice.pending) }
    }

    fun dismissDeleted() {
        deleted.value = null
    }

    fun refresh() {
        val current = state.value.account ?: return
        viewModelScope.launch { sync.sync(current, SyncReason.PULL_TO_REFRESH) }
    }

    private data class Query(val account: Account?, val filter: TimelineFilter, val columns: Int, val stack: Boolean)

    private companion object {
        const val KEY_FILTER = "filter"
        const val KEY_COLUMNS = "columns"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
