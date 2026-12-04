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
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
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
    /** True when [results] answer [query]; false while it is empty or its results are not there yet. */
    val searched: Boolean = false,
    /** False while the device has no network; search still covers the index on the device (SPEC §6.3). */
    val online: Boolean = true,
) {
    /** A finished search without results (SPEC §6.3 empty state). */
    val noResults: Boolean get() = searched && results.isEmpty()
}

/** Search over the local index (SPEC §7.7; chips, smart albums and the command palette come in M5). */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    network: NetworkMonitor,
) : ViewModel() {

    private val query = MutableStateFlow("")

    /** The results with the query they answer; the previous results stay while the next query runs. */
    private val results = combine(accounts.currentAccount, query.debounce(DEBOUNCE_MS)) { account, text ->
        account to text
    }
        .mapLatest { (account, text) ->
            if (account == null || text.isBlank()) {
                null
            } else {
                val entries = library.search(account.id, text)
                text to TimelineSections.flatten(
                    TimelineSections.group(entries, Grouping.MONTH, ZoneId.systemDefault()),
                )
            }
        }

    val state: StateFlow<SearchUiState> = combine(query, results, network.online) { text, results, online ->
        SearchUiState(
            query = text,
            results = results?.second.orEmpty(),
            searched = text.isNotBlank() && results?.first == text,
            online = online,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    private companion object {
        const val DEBOUNCE_MS = 250L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
