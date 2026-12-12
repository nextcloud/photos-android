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
import com.nextcloud.photos.core.data.sharing.PartnerSharing
import com.nextcloud.photos.core.domain.sharing.PartnerShares
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.PartnerSettings
import com.nextcloud.photos.core.model.ReceivedShare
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Settings › Partner sharing (SH-8). */
data class PartnerSharingUiState(
    val settings: PartnerSettings = PartnerSettings(),
    /** Folders shared with the user that can be added; empty until [loaded]. */
    val candidates: List<ReceivedShare> = emptyList(),
    val loaded: Boolean = false,
    /** Adding or removing a folder (its photos are read or dropped). */
    val working: Boolean = false,
    val failure: NetworkFailure? = null,
    /** "Share my photos with a partner…" is offered: the server has the Sharing API for SH-7. */
    val canShareOwn: Boolean = false,
    /** The upload folder to share, once looked up; [PartnerSharingViewModel.shareOwnShown] clears it. */
    val shareOwn: Pair<Long, String>? = null,
) {
    /** Read, and no folder is shared with the user or added. */
    val nothingShared: Boolean
        get() = loaded && failure == null && candidates.isEmpty() && settings.folders.isEmpty()

    fun isIncluded(share: ReceivedShare) = settings.folders.any { it.path == share.path }

    /** Partner folders no longer shared with the user (or moved): they can only be removed. */
    val stale: List<PartnerFolder>
        get() = if (loaded && failure == null) PartnerShares.stale(settings, candidates) else emptyList()
}

@HiltViewModel
class PartnerSharingViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val partners: PartnerSharing,
    features: ServerFeaturesRepository,
) : ViewModel() {
    private val local = MutableStateFlow(PartnerSharingUiState())

    private val account = accounts.currentAccount

    val state: StateFlow<PartnerSharingUiState> = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(PartnerSettings() to false)
        } else {
            combine(partners.settings(account.id), features.observe(account.id)) { settings, features ->
                settings to (features?.sharingApi == true)
            }
        }
    }.combine(local) { (settings, canShare), local -> local.copy(settings = settings, canShareOwn = canShare) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PartnerSharingUiState())

    init {
        load()
    }

    /** Reads the folders shared with the user. */
    fun load() {
        viewModelScope.launch {
            val account = account.first() ?: return@launch
            val result = attempt { partners.candidates(account) }
            local.update { state ->
                result.fold(
                    onSuccess = { state.copy(candidates = it, loaded = true, failure = null) },
                    onFailure = { state.copy(loaded = true, failure = failure(it)) },
                )
            }
        }
    }

    fun setIncluded(share: ReceivedShare, included: Boolean) = work { partners.setIncluded(it, share, included) }

    fun remove(folder: PartnerFolder) = work { partners.remove(it, folder) }

    fun setShownInLibrary(shown: Boolean) {
        viewModelScope.launch { account.first()?.let { partners.setShownInLibrary(it.id, shown) } }
    }

    /** "Share my photos with a partner…": looks up the upload folder, then [PartnerSharingUiState.shareOwn]. */
    fun shareOwn() = work { account ->
        partners.ownPhotoFolder(account)?.let { folder -> local.update { it.copy(shareOwn = folder) } }
            ?: throw NetworkException(NetworkFailure.OTHER, "Upload folder not found")
    }

    fun shareOwnShown() = local.update { it.copy(shareOwn = null) }

    private fun work(block: suspend (Account) -> Unit) {
        if (local.value.working) return
        local.update { it.copy(working = true, failure = null) }
        viewModelScope.launch {
            val account = account.first()
            val result = if (account == null) Result.success(Unit) else attempt { block(account) }
            local.update { it.copy(working = false, failure = result.exceptionOrNull()?.let(::failure)) }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: NetworkException) {
        PhotosLog.w(TAG, "Partner sharing failed", e)
        Result.failure(e)
    }

    private fun failure(error: Throwable) = (error as? NetworkException)?.failure ?: NetworkFailure.OTHER

    private companion object {
        const val TAG = "PartnerSharing"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
