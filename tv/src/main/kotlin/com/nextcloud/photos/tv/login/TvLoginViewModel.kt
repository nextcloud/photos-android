/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.SignInService
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.network.LoginFlowService
import com.nextcloud.photos.core.network.LoginFlowSession
import com.nextcloud.photos.core.network.LoginGrant
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/** Login Flow v2 as the TV needs it: start for a server, then poll until the user grants access on another device. */
interface TvLoginFlow {
    suspend fun start(serverUrl: String): LoginFlowSession

    /** Null while access is not granted yet. */
    suspend fun poll(session: LoginFlowSession): LoginGrant?
}

class LibraryTvLoginFlow @Inject constructor(private val service: LoginFlowService) : TvLoginFlow {
    override suspend fun start(serverUrl: String) = service.start(serverUrl)

    override suspend fun poll(session: LoginFlowSession) = service.poll(session)
}

/** Why the login stopped. */
enum class TvLoginError {
    UNREACHABLE,
    UNTRUSTED_CERTIFICATE,
    NOT_NEXTCLOUD,
    UNSUPPORTED_VERSION,
    NOT_ALLOWED,
    EXPIRED,
    OTHER,
}

/** What the login screen can do. */
data class TvLoginActions(
    val onAddressChange: (String) -> Unit = {},
    val onContinue: () -> Unit = {},
    val onConfirmUnencrypted: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onCertificate: (Boolean) -> Unit = {},
    /** Adding another account: back to the account shown before; null on the first login. */
    val onCancel: (() -> Unit)? = null,
)

/** The steps of the TV's login (SPEC §9, as iOS §15.3 TV-1). */
sealed interface TvLoginStep {
    /** The server address is typed (remote, voice or the phone's keyboard). */
    data object Address : TvLoginStep

    /** An http:// server: "Connect without encryption?" first. */
    data class ConfirmUnencrypted(val serverUrl: String, val host: String) : TvLoginStep

    data object Connecting : TvLoginStep

    /** The flow's login link as a QR code; the TV polls until the phone grants access. */
    data class Waiting(val loginUrl: String, val host: String) : TvLoginStep

    /** Access was granted; the account is checked and added. */
    data object SigningIn : TvLoginStep
}

data class TvLoginUiState(
    val address: String = "",
    val step: TvLoginStep = TvLoginStep.Address,
    val error: TvLoginError? = null,
    /** Set by the organisation (MDM): only this server. */
    val managedServerUrl: String? = null,
    /** The account was added and is shown now. */
    val done: Boolean = false,
)

/**
 * The TV's login (SPEC §9, as iOS TV-1): only the server address is typed; the password is entered on a phone. The TV
 * starts Login Flow v2 and shows the flow's link as a QR code; the phone (any camera, or the Photos app, which asks
 * "Sign in this TV?") opens it, the user grants access there, and the TV, which polls the flow, gets an app password
 * of its own. An expired flow (20 minutes) says so.
 */
@HiltViewModel
class TvLoginViewModel @Inject constructor(
    private val flow: TvLoginFlow,
    private val signIn: SignInService,
    private val clock: Clock,
    managed: ManagedConfigurationRepository,
) : ViewModel() {
    private val managedServer = managed.current().serverUrl
    private val _state = MutableStateFlow(
        TvLoginUiState(address = managedServer.orEmpty(), managedServerUrl = managedServer),
    )
    val state: StateFlow<TvLoginUiState> = _state.asStateFlow()
    private var job: Job? = null

    fun onAddressChange(address: String) = _state.update { it.copy(address = address, error = null) }

    /** "Continue": an http:// server asks first, any other starts the flow. */
    fun onContinue() {
        val url = normalize(_state.value.address) ?: return
        if (managedServer != null && url.trimEnd('/') != managedServer.trimEnd('/')) {
            _state.update { it.copy(error = TvLoginError.NOT_ALLOWED) }
            return
        }
        if (url.startsWith("http://")) {
            _state.update { it.copy(step = TvLoginStep.ConfirmUnencrypted(url, host(url)), error = null) }
        } else {
            start(url)
        }
    }

    fun onConfirmUnencrypted() {
        val step = _state.value.step as? TvLoginStep.ConfirmUnencrypted ?: return
        start(step.serverUrl)
    }

    /** "Use another server", or the http:// question answered with Cancel. */
    fun onBack() {
        job?.cancel()
        _state.update { it.copy(step = TvLoginStep.Address) }
    }

    private fun start(serverUrl: String) {
        job?.cancel()
        _state.update { it.copy(step = TvLoginStep.Connecting, error = null) }
        job = viewModelScope.launch {
            try {
                val session = flow.start(serverUrl)
                _state.update { it.copy(step = TvLoginStep.Waiting(session.loginUrl, host(serverUrl))) }
                val grant = waitForGrant(session) ?: run {
                    _state.update { it.copy(step = TvLoginStep.Address, error = TvLoginError.EXPIRED) }
                    return@launch
                }
                _state.update { it.copy(step = TvLoginStep.SigningIn) }
                signIn.signIn(grant.serverUrl, grant.loginName, grant.appPassword)
                // The account is there now and current; the app shows its library.
                _state.update { it.copy(done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "TV login failed: ${e.failure}")
                _state.update { it.copy(step = TvLoginStep.Address, error = e.failure.toError()) }
            }
        }
    }

    /** Polls every [POLL_MILLIS] until access is granted; null once the flow expired. */
    private suspend fun waitForGrant(session: LoginFlowSession): LoginGrant? {
        val until = clock.millis() + FLOW_LIFETIME_MILLIS
        while (clock.millis() < until) {
            delay(POLL_MILLIS)
            val grant = try {
                flow.poll(session)
            } catch (e: NetworkException) {
                // The server forgets an expired flow: a 404 ends it, a network hiccup is tried again.
                if (e.failure == NetworkFailure.UNREACHABLE) null else return null
            }
            if (grant != null) return grant
        }
        return null
    }

    private fun NetworkFailure.toError() = when (this) {
        NetworkFailure.UNREACHABLE -> TvLoginError.UNREACHABLE
        NetworkFailure.UNTRUSTED_CERTIFICATE -> TvLoginError.UNTRUSTED_CERTIFICATE
        NetworkFailure.NOT_NEXTCLOUD -> TvLoginError.NOT_NEXTCLOUD
        NetworkFailure.UNSUPPORTED_VERSION -> TvLoginError.UNSUPPORTED_VERSION
        NetworkFailure.SERVER_NOT_ALLOWED -> TvLoginError.NOT_ALLOWED
        else -> TvLoginError.OTHER
    }

    companion object {
        private const val TAG = "TvLogin"
        const val POLL_MILLIS = 2_000L

        /** The server keeps a Login Flow v2 for 20 minutes. */
        const val FLOW_LIFETIME_MILLIS = 20 * 60_000L

        /** "cloud.example.com" → "https://cloud.example.com"; null for an empty address. */
        fun normalize(address: String): String? {
            val trimmed = address.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase()
            return if (lower.startsWith("http://") || lower.startsWith("https://")) trimmed else "https://$trimmed"
        }

        fun host(url: String): String = url.substringAfter("://").substringBefore('/')
    }
}
