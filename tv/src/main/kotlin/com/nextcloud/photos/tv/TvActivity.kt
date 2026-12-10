/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.tv.channel.TvLink
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.accountImages
import com.nextcloud.photos.tv.login.TvLoginActions
import com.nextcloud.photos.tv.login.TvLoginScreen
import com.nextcloud.photos.tv.login.TvLoginViewModel
import com.nextcloud.photos.tv.ui.TvTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The TV app's one activity (SPEC §9): the login until there is an account, then Home. */
@AndroidEntryPoint
class TvActivity : ComponentActivity() {
    @Inject
    lateinit var imageLoader: ImageLoader

    /** A link from the home screen's channel, until it is opened. */
    private val link = MutableStateFlow<TvLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) link.value = TvLink.parse(intent?.dataString)
        setContent {
            TvTheme {
                val root: TvRootViewModel = hiltViewModel()
                val state by root.state.collectAsStateWithLifecycle()
                when (val current = state) {
                    TvRootState.Loading -> Unit
                    TvRootState.SignedOut -> Login(root.certificates)
                    is TvRootState.SignedIn -> SignedIn(current.account)
                }
            }
        }
    }

    @Composable
    private fun SignedIn(account: Account) {
        val images = remember(account.id, account.serverUrl) { accountImages(account, imageLoader) }
        val pending by link.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalTvImages provides images) {
            TvNavigation(account, pending, onLinkOpened = { link.value = null })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TvLink.parse(intent.dataString)?.let { link.value = it }
    }
}

@Composable
private fun Login(certificates: CertificateTrust) {
    val login: TvLoginViewModel = hiltViewModel()
    val state by login.state.collectAsStateWithLifecycle()
    val certificate by certificates.pending.collectAsStateWithLifecycle()
    TvLoginScreen(
        state,
        certificate,
        TvLoginActions(
            onAddressChange = login::onAddressChange,
            onContinue = login::onContinue,
            onConfirmUnencrypted = login::onConfirmUnencrypted,
            onBack = login::onBack,
            onCertificate = certificates::answer,
        ),
    )
}

sealed interface TvRootState {
    data object Loading : TvRootState

    data object SignedOut : TvRootState

    data class SignedIn(val account: Account) : TvRootState
}

/** Signed in or not: the TV shows the account chosen last (one account; no switcher yet, as iOS). */
@HiltViewModel
class TvRootViewModel @Inject constructor(accounts: AccountRepository, val certificates: CertificateTrust) :
    ViewModel() {
    val state: StateFlow<TvRootState> = accounts.currentAccount
        .map { account -> account?.let { TvRootState.SignedIn(it) } ?: TvRootState.SignedOut }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TvRootState.Loading)
}
