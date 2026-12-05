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
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.albums.AlbumSharingRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.sharing.AlbumSharingRules
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumSharing
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the album's share sheet shows (SPEC §7.6 SH-1, SH-2). */
data class AlbumShareUiState(
    val albumName: String = "",
    val status: Status = Status.LOADING,
    /** As the server has it; null until read. */
    val sharing: AlbumSharing? = null,
    val query: String = "",
    /** Users and groups matching [query]. */
    val results: List<AlbumCollaborator> = emptyList(),
    /** A change is on its way to the server. */
    val working: Boolean = false,
    /** The last change failed; what the server has shows. */
    val changeFailed: ChangeFailure? = null,
    /** The public link people open, when the album has one. */
    val link: String? = null,
    val linkAvailability: PublicLinkAvailability = PublicLinkAvailability.AVAILABLE,
    /** The server is reached over http: the link can be read on the way. */
    val unencrypted: Boolean = false,
) {
    enum class Status {
        LOADING,
        READY,

        /** The album was made or renamed here and the server does not have it yet. */
        WAITING_FOR_SYNC,

        /** Reading who it is shared with failed (offline or server error). */
        FAILED,
    }

    enum class ChangeFailure { OFFLINE, REFUSED }

    val people: List<AlbumCollaborator> get() = sharing?.people.orEmpty()

    /** Results not shared with yet. */
    fun isShared(sharee: AlbumCollaborator): Boolean = people.any { it.key == sharee.key }
}

/**
 * The share sheet of an own album (SH-1 users and groups, SH-2 public link). Changes go to the server at once and
 * the sheet shows what the server has afterwards. A public link is offered only when the device's management allows
 * external sharing and the server allows public links without a password or expiry date (album links can have
 * neither).
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class AlbumShareViewModel @Inject constructor(
    private val accounts: AccountRepository,
    features: ServerFeaturesRepository,
    managed: ManagedConfigurationRepository,
    private val albums: AlbumRepository,
    private val repository: AlbumSharingRepository,
) : ViewModel() {
    private val ui = MutableStateFlow(AlbumShareUiState())
    private val albumId = MutableStateFlow<Long?>(null)
    private var loadJob: Job? = null

    private val serverFeatures = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    private val availability = combine(serverFeatures, managed.configuration) { features, configuration ->
        linkAvailability(features, configuration.disableExternalSharing)
    }.distinctUntilChanged()

    private val albumName = combine(accounts.currentAccount, albumId) { account, id -> account to id }
        .flatMapLatest { (account, id) ->
            if (account == null || id == null) flowOf("") else albums.album(account.id, id).map { it?.name.orEmpty() }
        }

    val state: StateFlow<AlbumShareUiState> =
        combine(ui, availability, albumName, accounts.currentAccount) { ui, availability, name, account ->
            val token = ui.sharing?.linkToken
            ui.copy(
                albumName = name,
                linkAvailability = availability,
                link = if (token != null && account != null) {
                    AlbumSharingRules.publicAlbumUrl(account.serverUrl, token)
                } else {
                    null
                },
                unencrypted = account != null && AlbumSharingRules.isUnencrypted(account.serverUrl),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AlbumShareUiState())

    init {
        viewModelScope.launch {
            ui.map { it.query.trim() }.distinctUntilChanged().debounce(SEARCH_DELAY_MS).collect { query ->
                search(query)
            }
        }
    }

    /** Shows [id]'s sharing; reads it from the server. */
    fun open(id: Long) {
        if (albumId.value == id && ui.value.status == AlbumShareUiState.Status.READY) return
        albumId.value = id
        reload()
    }

    fun reload() {
        val id = albumId.value ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            if (repository.remoteName(account.id, id) == null) {
                ui.update { it.copy(status = AlbumShareUiState.Status.WAITING_FOR_SYNC) }
                return@launch
            }
            ui.update { it.copy(status = AlbumShareUiState.Status.LOADING) }
            val sharing = attempt { repository.load(account, id) }
            ui.update {
                if (sharing == null) {
                    it.copy(status = AlbumShareUiState.Status.FAILED)
                } else {
                    it.copy(status = AlbumShareUiState.Status.READY, sharing = sharing)
                }
            }
        }
    }

    fun setQuery(query: String) = ui.update { it.copy(query = query) }

    fun add(sharee: AlbumCollaborator) = change { people -> people + sharee }

    fun remove(collaborator: AlbumCollaborator) = change { list -> list.filterNot { it.key == collaborator.key } }

    /** Creates or removes the public link; creating only when [AlbumShareUiState.linkAvailability] allows it. */
    fun setLink(on: Boolean) {
        if (on && state.value.linkAvailability != PublicLinkAvailability.AVAILABLE) return
        change { list ->
            val others = list.filterNot { it.type == AlbumCollaborator.Type.LINK }
            if (on) others + AlbumCollaborator.newLink() else others
        }
    }

    fun changeFailureShown() = ui.update { it.copy(changeFailed = null) }

    private fun change(transform: (List<AlbumCollaborator>) -> List<AlbumCollaborator>) {
        val id = albumId.value ?: return
        val base = ui.value.sharing?.collaborators ?: return
        if (ui.value.working) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            ui.update { it.copy(working = true, changeFailed = null) }
            var failure: AlbumShareUiState.ChangeFailure? = null
            val updated = attempt({ failure = it }) { repository.update(account, id, base, transform(base)) }
            ui.update {
                it.copy(
                    working = false,
                    sharing = updated ?: it.sharing,
                    changeFailed = failure,
                    query = if (updated != null) "" else it.query,
                )
            }
        }
    }

    private suspend fun search(query: String) {
        if (query.length < MIN_QUERY) {
            ui.update { it.copy(results = emptyList()) }
            return
        }
        val account: Account = accounts.currentAccount.first() ?: return
        val results = attempt { repository.search(account, query) }.orEmpty()
        ui.update { if (it.query.trim() == query) it.copy(results = results) else it }
    }

    private suspend fun <T> attempt(
        onFailure: (AlbumShareUiState.ChangeFailure) -> Unit = {},
        block: suspend () -> T,
    ): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        PhotosLog.w(TAG, "Album sharing failed", e)
        onFailure(
            if ((e as? NetworkException)?.failure == NetworkFailure.UNREACHABLE) {
                AlbumShareUiState.ChangeFailure.OFFLINE
            } else {
                AlbumShareUiState.ChangeFailure.REFUSED
            },
        )
        null
    }

    private companion object {
        const val TAG = "AlbumShare"
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEARCH_DELAY_MS = 300L

        /** As iOS: one letter finds too much. */
        const val MIN_QUERY = 2
    }
}

/** Whether album sharing shows at all: the server has the Photos albums and sharing is on (SPEC §5.2). */
fun albumSharingAvailable(features: ServerFeatures?): Boolean = features?.photosDav == true && features.sharing

/** Whether an album can get a public link on this server and device (SH-2, §5.1). */
fun linkAvailability(features: ServerFeatures?, externalSharingDisabled: Boolean): PublicLinkAvailability =
    AlbumSharingRules.publicLinkAvailability(
        externalSharingDisabled = externalSharingDisabled,
        publicLinksEnabled = features?.publicLinks == true,
        passwordEnforced = features?.publicLinkPasswordEnforced == true,
        expiryEnforced = features?.publicLinkExpiryEnforced == true,
    )
