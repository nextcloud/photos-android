/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.family.FamilyAction
import com.nextcloud.photos.core.data.family.FamilyLibrary
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.domain.family.FamilySuggestion
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A suggestion with its photos as the library has them, newest first. */
data class FamilySuggestionUi(val suggestion: FamilySuggestion, val items: List<MediaItem>)

data class FamilySuggestionsUiState(
    val settings: FamilyLibrarySettings = FamilyLibrarySettings(),
    val suggestions: List<FamilySuggestionUi> = emptyList(),
    val loading: Boolean = false,
    /** Photos done of a move or copy that runs, and how many there are. */
    val progress: Pair<Int, Int>? = null,
    /** Photos the user left out of a suggestion in Review. */
    val deselected: Set<Long> = emptySet(),
    /** How many photos the last move or copy could not add. */
    val failed: Int = 0,
) {
    val top: FamilySuggestionUi? get() = suggestions.firstOrNull()?.takeIf { settings.isSetUp }

    /** The photos of [suggestion] still chosen in Review. */
    fun chosen(suggestion: FamilySuggestionUi) = suggestion.items.filter { it.fileId !in deselected }
}

/** What the card and Review do. */
data class FamilySuggestionActions(
    val onApply: (FamilyAction, List<MediaItem>) -> Unit = { _, _ -> },
    val onDismiss: (List<Long>) -> Unit = {},
    val onReview: () -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onOptions: () -> Unit = {},
)

/** The family library's suggestions: the card in Memories and Review (SPEC §8, as iOS `FamilySuggestionCard`). */
@HiltViewModel
class FamilySuggestionsViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val family: FamilyLibrary,
    sync: LibrarySync,
) : ViewModel() {
    private val deselected = MutableStateFlow<Set<Long>>(emptySet())
    private val failed = MutableStateFlow(0)

    val state: StateFlow<FamilySuggestionsUiState> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(FamilySuggestionsUiState())
        } else {
            val suggestions = family.state(account.id).mapLatest { state ->
                state to state.suggestions.map { FamilySuggestionUi(it, family.items(account.id, it)) }
            }
            combine(family.settings(account.id), suggestions, deselected, failed) {
                    settings,
                    (state, list),
                    off,
                    failed,
                ->
                FamilySuggestionsUiState(settings, list, state.loading, state.progress, off, failed)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FamilySuggestionsUiState())

    init {
        // Suggestions are looked for when Memories shows and after each sync (at most every 30 minutes, as iOS).
        viewModelScope.launch {
            accounts.currentAccount.flatMapLatest { account ->
                account?.let { sync.status(it.id).map { status -> it to status.lastSuccess } } ?: flowOf(null)
            }.distinctUntilChanged().collect { pair -> pair?.first?.let { family.refresh(it) } }
        }
    }

    fun refresh() = withAccount { family.refresh(it, force = true) }

    /** The tap is the confirmation (as iOS): moves or copies [items] into the family folder. */
    fun apply(action: FamilyAction, items: List<MediaItem>) = withAccount { account ->
        failed.value = family.apply(account, action, items)
        deselected.update { it - items.map(MediaItem::fileId).toSet() }
    }

    /** Never suggests these photos again. */
    fun dismiss(fileIds: List<Long>) = withAccount { account ->
        family.dismiss(account.id, fileIds)
        deselected.update { it - fileIds.toSet() }
    }

    fun toggle(fileId: Long) = deselected.update { if (fileId in it) it - fileId else it + fileId }

    private fun withAccount(block: suspend (Account) -> Unit) {
        viewModelScope.launch { accounts.currentAccount.first()?.let { block(it) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
