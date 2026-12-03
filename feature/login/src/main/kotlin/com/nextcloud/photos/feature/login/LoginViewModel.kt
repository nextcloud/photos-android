/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.android.common.ui.login.model.LoginFlowCredentials
import com.nextcloud.android.common.ui.login.qr.LoginQrCodeParser
import com.nextcloud.photos.core.data.accounts.SignInService
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.sso.SsoAccounts
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Signs in with credentials from Login Flow v2 (the android-common screen), a scanned QR code or an nc://login link.
 * QR codes and links only fill a confirmation; nothing is sent before the user confirms (SPEC §5.1).
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val signInService: SignInService,
    private val ssoAccounts: SsoAccounts,
    managed: ManagedConfigurationRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        LoginUiState(filesAppAvailable = ssoAccounts.isAvailable(), managedServerUrl = managed.current().serverUrl),
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    /** Login Flow v2 completed in the browser: the user already confirmed there. */
    fun onLoginFlowCompleted(credentials: LoginFlowCredentials) {
        signIn(credentials.server, credentials.loginName, credentials.appPassword)
    }

    /** Content of a scanned QR code or an nc://login link. */
    fun onLoginLink(content: String) {
        val credentials = LoginQrCodeParser.parse(content)
        _state.update {
            if (credentials == null) {
                it.copy(scanning = false, error = SignInError.INVALID_LINK)
            } else {
                it.copy(
                    scanning = false,
                    confirmation = LoginConfirmation(
                        credentials.server,
                        credentials.loginName,
                        credentials.appPassword,
                    ),
                )
            }
        }
    }

    /** Single sign-on: let the user pick an account of the Files app, then sign in with it. */
    fun onUseFilesApp(activity: Activity) {
        if (_state.value.signingIn) return
        viewModelScope.launch {
            val account = ssoAccounts.pick(activity) ?: return@launch
            runSignIn { signInService.signInWithFilesApp(account) }
        }
    }

    fun onConfirm() {
        val confirmation = _state.value.confirmation ?: return
        _state.update { it.copy(confirmation = null) }
        signIn(confirmation.serverUrl, confirmation.loginName, confirmation.appPassword)
    }

    fun onDismissConfirmation() = _state.update { it.copy(confirmation = null) }

    fun onDismissError() = _state.update { it.copy(error = null) }

    fun onScanQrCode() = _state.update { it.copy(scanning = true) }

    fun onCloseScanner() = _state.update { it.copy(scanning = false) }

    private fun signIn(serverUrl: String, loginName: String, appPassword: String) {
        if (_state.value.signingIn) return
        _state.update { it.copy(signingIn = true, error = null) }
        viewModelScope.launch { runSignIn { signInService.signIn(serverUrl, loginName, appPassword) } }
    }

    private suspend fun runSignIn(block: suspend () -> Account) {
        _state.update { it.copy(signingIn = true, error = null) }
        val result = runCatching { block() }
        _state.update { state ->
            result.fold(
                onSuccess = { state.copy(signingIn = false, signedIn = it) },
                onFailure = { state.copy(signingIn = false, error = it.toSignInError()) },
            )
        }
    }

    private fun Throwable.toSignInError(): SignInError = when ((this as? NetworkException)?.failure) {
        NetworkFailure.UNREACHABLE -> SignInError.UNREACHABLE
        NetworkFailure.UNTRUSTED_CERTIFICATE -> SignInError.UNTRUSTED_CERTIFICATE
        NetworkFailure.UNAUTHORIZED -> SignInError.UNAUTHORIZED
        NetworkFailure.MAINTENANCE -> SignInError.MAINTENANCE
        NetworkFailure.NOT_NEXTCLOUD -> SignInError.NOT_NEXTCLOUD
        NetworkFailure.UNSUPPORTED_VERSION -> SignInError.UNSUPPORTED_VERSION
        NetworkFailure.FILES_APP_TOO_OLD -> SignInError.FILES_APP_TOO_OLD
        NetworkFailure.SERVER_NOT_ALLOWED -> SignInError.SERVER_NOT_ALLOWED
        NetworkFailure.OTHER, null -> SignInError.OTHER
    }
}
