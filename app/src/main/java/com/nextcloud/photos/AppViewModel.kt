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
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerFeatures
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppUiState {
    data object Loading : AppUiState

    data object SignedOut : AppUiState

    data class SignedIn(val current: Account, val accounts: List<Account>, val features: ServerFeatures?) : AppUiState
}

/** Decides between sign-in and the library, and switches accounts (SPEC §4.3). */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
) : ViewModel() {

    private val currentFeatures = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    val state: StateFlow<AppUiState> =
        combine(accounts.currentAccount, accounts.accounts, currentFeatures) { current, all, serverFeatures ->
            if (current == null) AppUiState.SignedOut else AppUiState.SignedIn(current, all, serverFeatures)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AppUiState.Loading)

    init {
        // Feature detection at app start and on account switch, at most hourly (SPEC §5.2).
        viewModelScope.launch {
            accounts.currentAccount.filterNotNull().distinctUntilChangedBy { it.id }.collect { account ->
                features.refresh(account)
            }
        }
    }

    fun switchTo(id: AccountId) {
        viewModelScope.launch { accounts.setCurrent(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
