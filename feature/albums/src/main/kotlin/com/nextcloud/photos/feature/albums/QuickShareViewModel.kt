/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.NothingToShareException
import com.nextcloud.photos.core.data.albums.QuickShareRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.sharing.AlbumSharingRules
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.feature.albums.QuickShareUiState.Failure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

/** What the quick share sheet shows (SPEC §7.6 SH-4). */
data class QuickShareUiState(
    val status: Status = Status.LOADING,
    /** "Shared on 7 Dec 2026": the album's name, before a suffix for a name that is taken. */
    val title: String = "",
    /** Own files of the selection: they go into the album. */
    val own: Int = 0,
    /** Files shared with the user: left out (only own files can be in the user's albums). */
    val notOwn: Int = 0,
    /** Photos copied into the album so far, while [Status.WORKING]. */
    val done: Int = 0,
    val failure: Failure? = null,
    /** The album made, with its final name, once [Status.DONE]. */
    val albumName: String? = null,
    val link: String? = null,
    val availability: PublicLinkAvailability = PublicLinkAvailability.AVAILABLE,
    val online: Boolean = true,
    /** The server is reached over http: the link can be read on the way. */
    val unencrypted: Boolean = false,
) {
    enum class Status {
        /** Counting the selection's own files. */
        LOADING,

        /** Says what will happen; "Create link" when it can. */
        READY,

        /** Creating the album, copying the photos in, adding the link. */
        WORKING,

        /** The link is there. */
        DONE,
    }

    enum class Failure { OFFLINE, REFUSED }

    /** "Create link" can be tapped. */
    val canCreate: Boolean
        get() = status == Status.READY && own > 0 && online && availability == PublicLinkAvailability.AVAILABLE
}

/**
 * Quick share of a selection (SH-4): a new album "Shared on <date>" with the selection's own photos and a public link,
 * then Copy, Share and QR code as in the album's share sheet (SH-2). Only offered where albums can be shared, and
 * the link only where the device's management and the server allow it, as for albums (SH-2). Needs a connection.
 */
@HiltViewModel
class QuickShareViewModel @Inject constructor(
    private val accounts: AccountRepository,
    features: ServerFeaturesRepository,
    managed: ManagedConfigurationRepository,
    network: NetworkMonitor,
    private val repository: QuickShareRepository,
) : ViewModel() {
    private val ui = MutableStateFlow(QuickShareUiState())
    private var fileIds: List<Long> = emptyList()
    private var job: Job? = null

    private val availability = combine(
        accounts.currentAccount.flatMapLatest { account ->
            if (account == null) flowOf(null) else features.observe(account.id)
        },
        managed.configuration,
    ) { features, configuration -> linkAvailability(features, configuration.disableExternalSharing) }

    val state: StateFlow<QuickShareUiState> =
        combine(ui, availability, network.online, accounts.currentAccount) { ui, availability, online, account ->
            ui.copy(
                availability = availability,
                online = online,
                unencrypted = account != null && AlbumSharingRules.isUnencrypted(account.serverUrl),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), QuickShareUiState())

    /** Shows what a quick share of [fileIds] into an album [title] does; counts their own files. */
    fun open(fileIds: List<Long>, title: String) {
        if (ui.value.status == QuickShareUiState.Status.WORKING) return
        this.fileIds = fileIds
        job?.cancel()
        ui.value = QuickShareUiState(title = title)
        job = viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val selection = repository.selection(account.id, fileIds)
            ui.update {
                it.copy(status = QuickShareUiState.Status.READY, own = selection.own, notOwn = selection.notOwn)
            }
        }
    }

    /** "Create link": the album, its photos and the link, all on the server. */
    fun create() {
        if (!state.value.canCreate) return
        val title = ui.value.title
        job = viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            ui.update { it.copy(status = QuickShareUiState.Status.WORKING, done = 0, failure = null) }
            try {
                val result = repository.share(account, fileIds, title) { done, _ -> ui.update { it.copy(done = done) } }
                ui.update {
                    it.copy(
                        status = QuickShareUiState.Status.DONE,
                        albumName = result.albumName,
                        own = result.added,
                        notOwn = result.notOwn,
                        link = AlbumSharingRules.publicAlbumUrl(account.serverUrl, result.token),
                    )
                }
            } catch (_: NothingToShareException) {
                // The selection's own files went meanwhile (deleted): nothing to share.
                ui.update { it.copy(status = QuickShareUiState.Status.READY, own = 0) }
            } catch (e: NetworkException) {
                failed(e, if (e.failure == NetworkFailure.UNREACHABLE) Failure.OFFLINE else Failure.REFUSED)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                failed(e, Failure.REFUSED)
            }
        }
    }

    private fun failed(e: Exception, failure: Failure) {
        PhotosLog.w(TAG, "Quick share failed", e)
        ui.update { it.copy(status = QuickShareUiState.Status.READY, failure = failure) }
    }

    /** The sheet closed: the next one starts afresh. Not while working (the sheet stays open meanwhile). */
    fun closed() {
        if (ui.value.status == QuickShareUiState.Status.WORKING) return
        job?.cancel()
        ui.value = QuickShareUiState()
    }

    private companion object {
        const val TAG = "QuickShare"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
