/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val results: List<GridItem> = emptyList(),
    /** False while the query is empty or the first result for it is not there yet. */
    val searched: Boolean = false,
)

/** Search over the local index (SPEC §7.7; chips, smart albums and the command palette come in M5). */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(accounts: AccountRepository, private val library: LibraryRepository) :
    ViewModel() {

    private val query = MutableStateFlow("")

    private val results = combine(accounts.currentAccount, query.debounce(DEBOUNCE_MS)) { account, text ->
        account to
            text
    }
        .mapLatest { (account, text) ->
            if (account == null || text.isBlank()) {
                null
            } else {
                val entries = library.search(account.id, text)
                TimelineSections.flatten(TimelineSections.group(entries, Grouping.MONTH, ZoneId.systemDefault()))
            }
        }

    val state: StateFlow<SearchUiState> = combine(query, results) { text, results ->
        SearchUiState(query = text, results = results.orEmpty(), searched = text.isNotBlank() && results != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    private companion object {
        const val DEBOUNCE_MS = 250L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
