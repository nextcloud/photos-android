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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.flow.combine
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

                    is TvRootState.SignedOut -> Login(root.certificates, key = "login-${current.attempt}")

                    is TvRootState.AddingAccount -> Login(
                        root.certificates,
                        key = "add-${current.attempt}",
                        onCancel = root::cancelAdding,
                        onDone = root::cancelAdding,
                    )

                    is TvRootState.SignedIn -> SignedIn(current.account, root::addAccount)
                }
            }
        }
    }

    @Composable
    private fun SignedIn(account: Account, onAddAccount: () -> Unit) {
        val images = remember(account.id, account.serverUrl) { accountImages(account, imageLoader) }
        val pending by link.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalTvImages provides images) {
            TvNavigation(account, pending, onLinkOpened = { link.value = null }, onAddAccount = onAddAccount)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TvLink.parse(intent.dataString)?.let { link.value = it }
    }
}

/** The login; [key] gives each "Add account" a fresh one. */
@Composable
private fun Login(
    certificates: CertificateTrust,
    key: String,
    onCancel: (() -> Unit)? = null,
    onDone: () -> Unit = {},
) {
    val login: TvLoginViewModel = hiltViewModel(key = key)
    val state by login.state.collectAsStateWithLifecycle()
    val certificate by certificates.pending.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onDone() }
    // Cancel stops the flow too, so a late grant does not add the account after all.
    val cancel = onCancel?.let {
        {
            login.onBack()
            it()
        }
    }
    if (cancel != null) BackHandler(onBack = cancel)
    TvLoginScreen(
        state,
        certificate,
        TvLoginActions(
            onAddressChange = login::onAddressChange,
            onContinue = login::onContinue,
            onConfirmUnencrypted = login::onConfirmUnencrypted,
            onBack = login::onBack,
            onCertificate = certificates::answer,
            onCancel = cancel,
        ),
    )
}

sealed interface TvRootState {
    data object Loading : TvRootState

    /** No account: the login; [attempt] gives each time a fresh one. */
    data class SignedOut(val attempt: Int) : TvRootState

    data class SignedIn(val account: Account) : TvRootState

    /** Settings › Add account: the login over the account shown, which Cancel or Back returns to. */
    data class AddingAccount(val account: Account, val attempt: Int) : TvRootState
}

/**
 * Signed in or not: the TV shows the account chosen last; Settings › Accounts shows another or adds one (the login
 * again, which ends with the new account shown).
 */
@HiltViewModel
class TvRootViewModel @Inject constructor(accounts: AccountRepository, val certificates: CertificateTrust) :
    ViewModel() {
    /** The number of the "Add account" being shown; null while none is. */
    private val adding = MutableStateFlow<Int?>(null)
    private var attempts = 0
    private var signedOut: TvRootState.SignedOut? = null

    val state: StateFlow<TvRootState> = combine(accounts.currentAccount, adding) { account, attempt ->
        when {
            account == null -> signedOut ?: TvRootState.SignedOut(++attempts).also { signedOut = it }
            attempt != null -> TvRootState.AddingAccount(account, attempt)
            else -> TvRootState.SignedIn(account)
        }.also { if (it !is TvRootState.SignedOut) signedOut = null }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TvRootState.Loading)

    fun addAccount() {
        adding.value = ++attempts
    }

    /** Cancelled, or done: the account shown (the new one once it was added). */
    fun cancelAdding() {
        adding.value = null
    }
}
