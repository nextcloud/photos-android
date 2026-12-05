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
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumsUiState(
    /** The server has the Photos app's albums (SPEC §5.2); without it the albums are hidden, not disabled. */
    val available: Boolean = false,
    /** Own albums can be shared (SH-1, SH-2): albums are available and sharing is on on the server. */
    val sharingAvailable: Boolean = false,
    val albums: List<Album> = emptyList(),
    /** False until the index answered. */
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The last refresh failed (offline, server error); the albums known from before still show. */
    val failure: NetworkFailure? = null,
    /** "3 items added to Lisbon", once (AL-4). */
    val added: AddedNotice? = null,
)

/** What an add to an album did, for a message. */
data class AddedNotice(val album: String, val result: AlbumAddResult)

/** Why a name can't be an album's name. */
enum class AlbumNameError { EMPTY, INVALID, EXISTS }

/**
 * The albums of the current account (SPEC §7.5 AL-1, AL-3, AL-4): the list in Collections, the add-to-album sheet and
 * the album menu. Changes go through the outbox and show at once.
 */
@HiltViewModel
class AlbumsViewModel @Inject constructor(
    accounts: AccountRepository,
    features: ServerFeaturesRepository,
    private val repository: AlbumRepository,
    private val offline: OfflineStore,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val ui = MutableStateFlow(AlbumsUiState())

    private val serverFeatures = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }

    private val available = serverFeatures.map { it?.photosDav == true }.distinctUntilChanged()

    private val sharingAvailable = serverFeatures.map { albumSharingAvailable(it) }.distinctUntilChanged()

    private val albums = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else repository.albums(account.id)
    }

    val state: StateFlow<AlbumsUiState> = combine(ui, available, sharingAvailable, albums) {
            ui,
            available,
            sharing,
            albums,
        ->
        ui.copy(available = available, sharingAvailable = sharing, albums = albums.orEmpty(), loaded = albums != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AlbumsUiState())

    init {
        viewModelScope.launch { available.collect { if (it) refresh(force = false) } }
    }

    /** Reads the album list from the server; without [force] only when it was not read for a while. */
    fun refresh(force: Boolean = true) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            ui.update { it.copy(refreshing = true) }
            val failure = try {
                repository.refresh(current, force)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Album list failed", e)
                (e as? NetworkException)?.failure ?: NetworkFailure.OTHER
            }
            ui.update { it.copy(refreshing = false, failure = failure) }
        }
    }

    /** Why [name] can't be the name of a new album, or of [albumId] when renaming; null when it can. */
    fun nameError(name: String, albumId: Long? = null): AlbumNameError? = albumNameError(
        name,
        state.value.albums.filter { it.id != albumId }.map { it.name },
    )

    fun create(name: String, location: String = "", then: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            then(repository.create(current.id, name.trim(), location.trim()))
        }
    }

    fun rename(albumId: Long, name: String) {
        viewModelScope.launch { account.first()?.let { repository.rename(it.id, albumId, name.trim()) } }
    }

    fun delete(albumId: Long) {
        viewModelScope.launch { account.first()?.let { repository.delete(it.id, albumId) } }
    }

    /** "Make available offline" on the album, or "Remove from offline" (AL-8, SPEC §7.19). */
    fun setOffline(albumId: Long, keep: Boolean) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            if (keep) offline.pinAlbum(current.id, albumId) else offline.unpinAlbum(current.id, albumId)
        }
    }

    /** Adds the photos to the album; the result shows as a message (AL-4). */
    fun add(albumId: Long, fileIds: List<Long>) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val name = state.value.albums.find { it.id == albumId }?.name ?: return@launch
            val result = repository.add(current.id, albumId, fileIds)
            ui.update { it.copy(added = AddedNotice(name, result)) }
        }
    }

    /** A new album with the photos in it. */
    fun createWith(name: String, fileIds: List<Long>) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val id = repository.create(current.id, name.trim())
            val result = repository.add(current.id, id, fileIds)
            ui.update { it.copy(added = AddedNotice(name.trim(), result)) }
        }
    }

    fun addedShown() = ui.update { it.copy(added = null) }

    private companion object {
        const val TAG = "Albums"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** Album names are path segments on the server: not blank, no slashes, unique among the user's albums. */
fun albumNameError(name: String, others: List<String>): AlbumNameError? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> AlbumNameError.EMPTY
        trimmed.any { it == '/' || it == '\\' } -> AlbumNameError.INVALID
        trimmed in others -> AlbumNameError.EXISTS
        else -> null
    }
}
