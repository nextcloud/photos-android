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
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.TimelineFolders
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The folder picker while it is open: the folder shown and its subfolders. */
data class FolderBrowser(
    val path: String = "/",
    val children: List<String> = emptyList(),
    val loading: Boolean = true,
    /** Why the listing failed (SPEC §6.3); the picker offers "Try again". */
    val failure: NetworkFailure? = null,
)

data class TimelineFoldersUiState(
    val folders: List<String> = emptyList(),
    val saving: Boolean = false,
    val error: Boolean = false,
    val browser: FolderBrowser? = null,
)

/** Settings › Library › Timeline folders (TL-7). */
@HiltViewModel
class TimelineFoldersViewModel @Inject constructor(
    private val accounts: AccountRepository,
    features: ServerFeaturesRepository,
    private val timelineFolders: TimelineFolders,
) : ViewModel() {

    private val local = MutableStateFlow(TimelineFoldersUiState())

    private val current = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    val state: StateFlow<TimelineFoldersUiState> = combine(local, current) { local, features ->
        local.copy(folders = features?.photos?.sourceFolders ?: PhotosConfig().sourceFolders)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TimelineFoldersUiState())

    fun remove(folder: String) = save(state.value.folders - folder)

    fun openBrowser() = browse("/")

    fun closeBrowser() = local.update { it.copy(browser = null) }

    fun browse(path: String) {
        local.update { it.copy(browser = FolderBrowser(path = path)) }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val result = runCatching { timelineFolders.subfolders(account, path) }
            result.exceptionOrNull()?.let {
                if (it is CancellationException) throw it
                PhotosLog.w(TAG, "Listing folders failed", it)
            }
            val failure = result.exceptionOrNull()?.let { (it as? NetworkException)?.failure ?: NetworkFailure.OTHER }
            local.update { state ->
                state.copy(
                    browser = state.browser?.takeIf {
                        it.path == path
                    }?.copy(children = result.getOrDefault(emptyList()), loading = false, failure = failure),
                )
            }
        }
    }

    /** "Up" in the picker. */
    fun browseUp() {
        val path = local.value.browser?.path ?: return
        browse(path.substringBeforeLast('/').ifEmpty { "/" })
    }

    /** Adds the folder shown in the picker. */
    fun addBrowsed() {
        val path = local.value.browser?.path ?: return
        local.update { it.copy(browser = null) }
        if (path !in state.value.folders) save(state.value.folders + path)
    }

    private fun save(folders: List<String>) {
        if (folders.isEmpty() || local.value.saving) return
        local.update { it.copy(saving = true, error = false) }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val result = runCatching { timelineFolders.set(account, folders) }
            result.exceptionOrNull()?.let { PhotosLog.w(TAG, "Saving timeline folders failed", it) }
            local.update { it.copy(saving = false, error = result.isFailure) }
        }
    }

    private companion object {
        const val TAG = "TimelineFolders"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
