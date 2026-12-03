/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppUiState {
    data object Loading : AppUiState

    data object SignedOut : AppUiState

    data class SignedIn(val current: Account, val accounts: List<Account>) : AppUiState
}

/** Decides between sign-in and the library, and switches accounts (SPEC §4.3). */
@HiltViewModel
class AppViewModel @Inject constructor(private val accounts: AccountRepository) : ViewModel() {

    val state: StateFlow<AppUiState> = combine(accounts.currentAccount, accounts.accounts) { current, all ->
        if (current == null) AppUiState.SignedOut else AppUiState.SignedIn(current, all)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AppUiState.Loading)

    fun switchTo(id: AccountId) {
        viewModelScope.launch { accounts.setCurrent(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
