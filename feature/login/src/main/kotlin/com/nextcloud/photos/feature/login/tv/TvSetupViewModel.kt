/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.domain.tv.TvLoginLink
import com.nextcloud.photos.core.model.Account
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The steps of signing in a TV from the phone (SPEC §9). */
sealed interface TvSetupStep {
    /** The camera reads the TV's QR code. */
    data object Scanning : TvSetupStep

    /** "Sign in Living room TV?" with the account whose server the TV logs in to. */
    data class Confirm(val link: TvLoginLink, val account: Account) : TvSetupStep

    /** The code is not a TV's login, or of a server none of the accounts is on. */
    data class NotOurs(val serverOfTv: Boolean) : TvSetupStep

    /** The server's page is open in the browser; the TV finishes by itself. */
    data object Opened : TvSetupStep
}

data class TvSetupUiState(val step: TvSetupStep = TvSetupStep.Scanning, val open: String? = null)

/**
 * Signing in a TV from the phone (SPEC §9, as iOS §22.2.2 without Apple's device picker): the phone scans the QR code
 * of the TV's login, checks that it is a Login Flow v2 page of the server of one of its accounts, asks "Sign in <TV>?"
 * and opens that page in the browser with the account's login name proposed. The user allows access there and the
 * TV, which polls the flow, gets an app password of its own; nothing secret goes from the phone to the TV.
 */
@HiltViewModel
class TvSetupViewModel @Inject constructor(private val accounts: AccountRepository) : ViewModel() {
    private val _state = MutableStateFlow(TvSetupUiState())
    val state: StateFlow<TvSetupUiState> = _state.asStateFlow()

    fun onScanned(text: String) {
        val link = TvLoginLink.parse(text)
        if (link == null) {
            _state.update { it.copy(step = TvSetupStep.NotOurs(serverOfTv = false)) }
            return
        }
        viewModelScope.launch {
            val current = accounts.currentAccount.first()
            val matching = accounts.accounts.first().filter { link.belongsTo(it.serverUrl) }
            // The account shown in the app when it is on that server, else the first that is.
            val account = matching.firstOrNull { it.id == current?.id } ?: matching.firstOrNull()
            _state.update {
                it.copy(
                    step = account?.let { TvSetupStep.Confirm(link, it) } ?: TvSetupStep.NotOurs(serverOfTv = true),
                )
            }
        }
    }

    /** "Continue": the TV's login page in the browser, the account's login name proposed. */
    fun onConfirm() {
        val step = _state.value.step as? TvSetupStep.Confirm ?: return
        _state.update { it.copy(step = TvSetupStep.Opened, open = step.link.forUser(step.account.loginName)) }
    }

    /** The browser was opened. */
    fun onOpened() = _state.update { it.copy(open = null) }

    fun onScanAgain() = _state.update { TvSetupUiState() }
}
