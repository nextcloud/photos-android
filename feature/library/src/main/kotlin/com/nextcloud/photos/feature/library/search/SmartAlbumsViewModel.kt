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
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.model.SmartAlbum
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SmartAlbumsUiState(
    val albums: List<SmartAlbum> = emptyList(),
    /** False until the albums on the device were read. */
    val loaded: Boolean = false,
)

/**
 * Collections › Smart albums (SR-5, as iOS `SmartAlbumsScreen`): the saved searches of all the user's devices, read
 * from `/.nextcloud-photos/smart-albums.json` when the list shows; renaming and deleting change it for all of them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SmartAlbumsViewModel @Inject constructor(accounts: AccountRepository, private val store: SmartAlbumStore) :
    ViewModel() {
    private val account = accounts.currentAccount

    val state: StateFlow<SmartAlbumsUiState> = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(SmartAlbumsUiState(loaded = true))
        } else {
            store.albums(account.id)
                .map { SmartAlbumsUiState(it, loaded = true) }
                .onStart { viewModelScope.launch { store.refresh(account) } }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SmartAlbumsUiState())

    fun refresh() {
        viewModelScope.launch { account.first()?.let { store.refresh(it, force = true) } }
    }

    fun rename(id: String, name: String) {
        val title = name.trim()
        if (title.isEmpty()) return
        viewModelScope.launch { account.first()?.let { store.rename(it, id, title) } }
    }

    fun delete(id: String) {
        viewModelScope.launch { account.first()?.let { store.delete(it, id) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
