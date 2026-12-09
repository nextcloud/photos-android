/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.backup.NotBackedUpSource
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.accounts.UnauthorizedOutcome
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.data.cast.TvCast
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.backup.BackupSummary
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.CertificateDetails
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.notifications.PushRegistrations
import com.nextcloud.photos.core.notifications.PushTransport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AppUiState {
    data object Loading : AppUiState

    data object SignedOut : AppUiState

    data class SignedIn(
        val current: Account,
        val accounts: List<Account>,
        val features: ServerFeatures?,
        /** The server rejected the current account's login (SPEC §4.3): offer "Log in again" and "Remove". */
        val needsLogin: Boolean = false,
        /** False while the device has no network (SPEC §6.3 offline banner). */
        val online: Boolean = true,
    ) : AppUiState
}

/** Decides between sign-in and the library, and switches accounts (SPEC §4.3). */
@HiltViewModel
@Suppress("LongParameterList") // what the whole app shows: accounts, theme, MDM, certificates, network, backup
class AppViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val health: AccountHealth,
    settingsRepository: SettingsRepository,
    managed: ManagedConfigurationRepository,
    private val certificates: CertificateTrust,
    network: NetworkMonitor,
    backupSettings: BackupSettingsStore,
    backupStatus: BackupStatusSource,
    notBackedUp: NotBackedUpSource,
    cast: TvCast,
    private val pushRegistrations: PushRegistrations,
    private val pushTransport: PushTransport,
) : ViewModel() {

    /** Chromecast works in this build (gplay with Play services, SPEC §7.12): memories offer "Show on TV". */
    val castSupported: StateFlow<Boolean> = cast.state.map { it != CastState.Unsupported }
        .stateIn(viewModelScope, SharingStarted.Eagerly, cast.state.value != CastState.Unsupported)

    /** A server certificate waiting for "Trust this certificate?" (SPEC §5.1). */
    val untrustedCertificate: StateFlow<CertificateDetails?> = certificates.pending

    fun answerCertificate(trust: Boolean) = certificates.answer(trust)

    /** Managed configuration (MDM); the activity applies disableScreenshots. */
    val managedConfiguration: StateFlow<ManagedConfiguration> =
        managed.configuration.stateIn(viewModelScope, SharingStarted.Eagerly, managed.current())

    /** Theme and colour settings for the whole app. */
    val settings: StateFlow<AppSettings> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /**
     * "Back up the photos of this phone?" is due: once per device after the first login, unless an organisation turned
     * backup off (SPEC §7.18.1, §5.1); never for the benchmarks' demo account.
     */
    val backupOffer: StateFlow<Boolean> = combine(
        backupSettings.offerShown,
        managed.configuration,
        accounts.currentAccount,
    ) { shown, configuration, account ->
        account != null && !account.isDemo && !shown && !configuration.disableBackup
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /**
     * The notification permission is asked for once, after the backup step (or right after the first login where an
     * organisation turned backup off), not at first launch (SPEC §7.21).
     */
    val notificationPrompt: StateFlow<Boolean> = combine(
        backupSettings.offerShown,
        managed.configuration,
        accounts.currentAccount,
        pushRegistrations.permissionAsked,
    ) { offerShown, configuration, account, asked ->
        account != null && !account.isDemo && !asked && (offerShown || configuration.disableBackup)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /** The question was answered (or not needed); when notifications are allowed, push may need an activity. */
    fun notificationPromptDone(activity: Activity?, allowed: Boolean) {
        viewModelScope.launch { pushRegistrations.setPermissionAsked() }
        if (allowed && activity != null) pushTransport.onActivity(activity)
    }

    /** The backup of the current account in one line, for the account menu (SPEC §7.18.7); null while off. */
    val backupSummary: StateFlow<BackupSummary?> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(null)
        } else {
            combine(backupStatus.status(account.id), notBackedUp.all(account.id)) { status, items ->
                BackupSummary.of(status, items.size)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _wipedAccount = MutableStateFlow<String?>(null)

    /** Label of an account the server removed with a remote wipe, until the user dismissed the notice. */
    val wipedAccount: StateFlow<String?> = _wipedAccount.asStateFlow()

    private val currentFeatures = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    val state: StateFlow<AppUiState> =
        combine(accounts.currentAccount, accounts.accounts, currentFeatures, health.needsLogin) {
                current,
                all,
                serverFeatures,
                rejected,
            ->
            if (current == null) {
                AppUiState.SignedOut
            } else {
                AppUiState.SignedIn(current, all, serverFeatures, needsLogin = current.id in rejected)
            }
        }.combine(network.online) { state, online ->
            if (state is AppUiState.SignedIn) state.copy(online = online) else state
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AppUiState.Loading)

    init {
        // Feature detection at app start and on account switch, at most hourly (SPEC §5.2).
        viewModelScope.launch {
            accounts.currentAccount.filterNotNull().distinctUntilChangedBy { it.id }.collect { account ->
                features.refresh(account).onFailure { error ->
                    // A 401 may mean a remote wipe (SPEC §4.3); otherwise the user has to log in again.
                    if ((error as? NetworkException)?.failure == NetworkFailure.UNAUTHORIZED &&
                        health.onUnauthorized(account) == UnauthorizedOutcome.WIPED
                    ) {
                        _wipedAccount.value = account.label
                    }
                }
            }
        }
    }

    fun switchTo(id: AccountId) {
        viewModelScope.launch { accounts.setCurrent(id) }
    }

    fun remove(id: AccountId) {
        viewModelScope.launch {
            accounts.remove(id)
            health.clear(id)
        }
    }

    fun dismissWipeNotice() {
        _wipedAccount.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
