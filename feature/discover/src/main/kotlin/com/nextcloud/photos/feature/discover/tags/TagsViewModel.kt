/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.tags.TagRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Tags view (TG-1): the tags on the user's photos with counts and covers. */
data class TagsUiState(
    val tags: List<Tag> = emptyList(),
    /** False until the database answered (skeleton instead of the empty state). */
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The last refresh failed; the tags known on the device still show. */
    val failure: NetworkFailure? = null,
    val online: Boolean = true,
)

/** The tags on the user's photos (TG-1), from the library database; read from the server when shown. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TagsViewModel @Inject constructor(
    accounts: AccountRepository,
    private val repository: TagRepository,
    network: NetworkMonitor,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val refresh = MutableStateFlow(Refresh())

    private val tags = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else repository.inUse(account.id)
    }

    val state: StateFlow<TagsUiState> = combine(tags, refresh, network.online) { tags, refresh, online ->
        TagsUiState(
            tags = tags.orEmpty(),
            loaded = tags != null,
            refreshing = refresh.running,
            failure = refresh.failure,
            online = online,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TagsUiState())

    init {
        // Read when shown and for each account.
        viewModelScope.launch { account.filterNotNull().distinctUntilChangedBy { it.id }.collect { refresh() } }
    }

    /** Reads the tags from the server again (pull to refresh). */
    fun refresh() {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            refresh.value = refresh.value.copy(running = true)
            val failure = try {
                repository.refreshList(current)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.d(TAG, "Tags not read", e)
                (e as? NetworkException)?.failure ?: NetworkFailure.OTHER
            }
            refresh.value = Refresh(running = false, failure = failure)
        }
    }

    private data class Refresh(val running: Boolean = false, val failure: NetworkFailure? = null)

    private companion object {
        const val TAG = "Tags"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
