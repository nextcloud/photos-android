/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.data.cleanup.SimilarComparison
import com.nextcloud.photos.core.data.diagnostics.DiagnosticsExporter
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.labels.ContentLabeling
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.LoadOriginals
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val accounts: List<Account> = emptyList(),
    val current: Account? = null,
    val features: ServerFeatures? = null,
    val refreshingFeatures: Boolean = false,
    val exporting: Boolean = false,
    /** A finished diagnostics export, until it was shared. */
    val export: File? = null,
    /** "Recognize what's in photos" (SR-7); null where the build cannot recognise (F-Droid). */
    val labeling: LabelingUiState? = null,
    /** "Find similar photos" (SPEC §7.15), in every build. */
    val similar: SimilarUiState = SimilarUiState(),
)

/** The switch of the similar-photo comparison and, while it is on, how many photos of the account were compared. */
data class SimilarUiState(val enabled: Boolean = true, val compared: Int = 0, val total: Int = 0)

/** The switch of the on-device recognition and, while it is on, how far it got in the current account. */
data class LabelingUiState(val enabled: Boolean, val labeled: Int = 0, val total: Int = 0)

/** Settings, accounts, server information and diagnostics (SPEC §7.25, §4.5). */
@HiltViewModel
@Suppress("TooManyFunctions") // one function per setting of the page
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val diagnostics: DiagnosticsExporter,
    private val contentLabeling: ContentLabeling,
    private val similarComparison: SimilarComparison,
    /** App lock (SPEC §7.25): its prompt tells it while it runs. */
    val appLock: AppLock,
) : ViewModel() {

    private val local = MutableStateFlow(SettingsUiState())

    private val currentFeatures = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    private val labeling: Flow<LabelingUiState?> = if (!contentLabeling.isAvailable) {
        flowOf(null)
    } else {
        combine(contentLabeling.enabled, accounts.currentAccount) { enabled, account -> enabled to account }
            .flatMapLatest { (enabled, account) ->
                if (!enabled || account == null) {
                    flowOf(LabelingUiState(enabled))
                } else {
                    contentLabeling.progress(account.id).map { LabelingUiState(true, it.labeled, it.total) }
                }
            }
    }

    private val similar: Flow<SimilarUiState> =
        combine(similarComparison.enabled, accounts.currentAccount) { enabled, account -> enabled to account }
            .flatMapLatest { (enabled, account) ->
                if (!enabled || account == null) {
                    flowOf(SimilarUiState(enabled))
                } else {
                    similarComparison.progress(account.id).map { SimilarUiState(true, it.compared, it.total) }
                }
            }

    val state: StateFlow<SettingsUiState> = combine(
        combine(
            local,
            settingsRepository.settings,
            accounts.accounts,
            accounts.currentAccount,
            currentFeatures,
        ) { local, settings, all, current, serverFeatures ->
            local.copy(settings = settings, accounts = all, current = current, features = serverFeatures)
        },
        labeling,
        similar,
    ) { state, labeling, similar ->
        state.copy(labeling = labeling, similar = similar)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState())

    fun setTheme(theme: ThemeMode) {
        viewModelScope.launch { settingsRepository.setTheme(theme) }
    }

    fun setColors(colors: ColorMode) {
        viewModelScope.launch { settingsRepository.setColors(colors) }
    }

    /** "Show memories" at the top of the Library (TL-3). */
    fun setShowMemories(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowMemories(enabled) }
    }

    /** "Recognize what's in photos" (SR-7); off deletes what was recognised. */
    fun setRecognizeContent(enabled: Boolean) {
        viewModelScope.launch { contentLabeling.setEnabled(enabled) }
    }

    /** "Find similar photos" (SPEC §7.15); off deletes what was compared. */
    fun setFindSimilar(enabled: Boolean) {
        viewModelScope.launch { similarComparison.setEnabled(enabled) }
    }

    fun setStackSimilar(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setStackSimilar(enabled) }
    }

    fun setLoadOriginals(mode: LoadOriginals) {
        viewModelScope.launch { settingsRepository.setLoadOriginals(mode) }
    }

    /** App lock on (after the user authenticated) or off. */
    fun setAppLock(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAppLock(enabled) }
    }

    fun setAppLockTimeout(timeout: AppLockTimeout) {
        viewModelScope.launch { settingsRepository.setAppLockTimeout(timeout) }
    }

    fun setAppLockHideInRecents(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAppLockHideInRecents(enabled) }
    }

    fun switchTo(id: AccountId) {
        viewModelScope.launch { accounts.setCurrent(id) }
    }

    fun remove(id: AccountId) {
        viewModelScope.launch {
            PhotosLog.i(TAG, "Removing an account")
            accounts.remove(id)
        }
    }

    /** "Check again" in Server information. */
    fun refreshFeatures() {
        val account = state.value.current ?: return
        local.update { it.copy(refreshingFeatures = true) }
        viewModelScope.launch {
            features.refresh(account, force = true)
            local.update { it.copy(refreshingFeatures = false) }
        }
    }

    fun exportDiagnostics(appVersion: String) {
        if (local.value.exporting) return
        local.update { it.copy(exporting = true) }
        viewModelScope.launch {
            val file = runCatching { diagnostics.export(appVersion) }
                .onFailure { PhotosLog.e(TAG, "Diagnostics export failed", it) }
                .getOrNull()
            local.update { it.copy(exporting = false, export = file) }
        }
    }

    fun onExportShared() = local.update { it.copy(export = null) }

    private companion object {
        const val TAG = "Settings"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
