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
import com.nextcloud.photos.core.data.albums.AlbumSortOrders
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.data.shortcuts.AlbumShortcuts
import com.nextcloud.photos.core.domain.albums.AlbumNameError
import com.nextcloud.photos.core.domain.albums.AlbumSorting
import com.nextcloud.photos.core.domain.albums.albumNameError
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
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
    /** The user's own albums. */
    val albums: List<Album> = emptyList(),
    /** Albums other users shared with the user (SH-3), in the same order. */
    val shared: List<Album> = emptyList(),
    /** False until the index answered. */
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The last refresh failed (offline, server error); the albums known from before still show. */
    val failure: NetworkFailure? = null,
    /** "3 items added to Lisbon", once (AL-4). */
    val added: AddedNotice? = null,
    /** The list's order (AL-1); [albums] are in it. */
    val sortOrder: AlbumSortOrder = AlbumSortOrder.DATE,
    /** The orders offered ("Recently changed" only where the server reports album changes). */
    val sortChoices: List<AlbumSortOrder> = AlbumSorting.choices(hasLastModified = false),
    /** Albums have descriptions on this server (Photos with the extended API, AL-7). */
    val descriptions: Boolean = false,
    /** The order of an album's photos (AL-2). */
    val photoOrder: AlbumPhotosSortOrder = AlbumPhotosSortOrder.DEFAULT,
) {
    /** An own or shared album. */
    fun album(id: Long): Album? = albums.find { it.id == id } ?: shared.find { it.id == id }
}

/** What an add to an album did, for a message. */
data class AddedNotice(val album: String, val result: AlbumAddResult)

/**
 * The albums of the current account (SPEC §7.5 AL-1, AL-3, AL-4): the list in Collections, the add-to-album sheet and
 * the album menu. Changes go through the outbox and show at once.
 */
@Suppress("TooManyFunctions") // the list's, the menu's and the add sheet's actions
@HiltViewModel
class AlbumsViewModel @Inject constructor(
    accounts: AccountRepository,
    features: ServerFeaturesRepository,
    private val repository: AlbumRepository,
    private val offline: OfflineStore,
    private val orders: AlbumSortOrders,
    private val shortcuts: AlbumShortcuts,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val ui = MutableStateFlow(AlbumsUiState())

    private val serverFeatures = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }.distinctUntilChanged()

    private val available = serverFeatures.map { it?.photosDav == true }.distinctUntilChanged()

    private val albums = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else repository.albums(account.id)
    }

    private val order = account.flatMapLatest { account ->
        if (account == null) flowOf(AlbumSortOrder.DEFAULT) else orders.albums(account.id)
    }

    private val photoOrder = account.flatMapLatest { account ->
        if (account == null) flowOf(AlbumPhotosSortOrder.DEFAULT) else orders.photos(account.id)
    }

    val state: StateFlow<AlbumsUiState> = combine(ui, serverFeatures, albums, order) { ui, features, albums, order ->
        val lastModified = features?.albumLastModified == true
        val (shared, own) = albums.orEmpty().partition { it.sharedWithMe }
        ui.copy(
            available = features?.photosDav == true,
            albums = AlbumSorting.sorted(own, order, lastModified),
            shared = AlbumSorting.sorted(shared, order, lastModified),
            loaded = albums != null,
            sortOrder = AlbumSorting.effective(order, lastModified),
            sortChoices = AlbumSorting.choices(lastModified),
            descriptions = features?.albumDescription == true,
            sharingAvailable = albumSharingAvailable(features),
        )
    }.combine(photoOrder) { state, photoOrder ->
        state.copy(photoOrder = photoOrder)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AlbumsUiState())

    /** The server keeps a chosen cover too (Photos with the extended API, AL-7), so the web shows it. */
    private suspend fun serverCovers(): Boolean = serverFeatures.first()?.albumCover == true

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

    fun create(name: String, location: String = "", description: String = "", then: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            then(repository.create(current.id, name.trim(), location.trim(), description.trim()))
        }
    }

    /** "Edit album" (AL-3): the description only where the server keeps it. */
    fun edit(albumId: Long, input: AlbumFieldsInput) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            repository.edit(
                current.id,
                albumId,
                input.name.trim(),
                input.location.trim(),
                input.description.trim().takeIf { input.withDescription },
            )
        }
    }

    /** The album list's order (AL-1); remembered, and on servers with the setting shared with the web app. */
    fun setSortOrder(order: AlbumSortOrder) {
        viewModelScope.launch { account.first()?.let { orders.setAlbums(it, order) } }
    }

    /** The order of an album's photos (AL-2); remembered, and shared with the web app where the server keeps it. */
    fun setPhotoOrder(order: AlbumPhotosSortOrder) {
        viewModelScope.launch { account.first()?.let { orders.setPhotos(it, order) } }
    }

    /** "Use as album cover" (AL-7), or with null the album's own cover again. */
    fun setCover(albumId: Long, fileId: Long?) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            repository.setCover(current, albumId, fileId, serverCover = serverCovers())
        }
    }

    /** Deletes an own album, or leaves one shared with the user (SH-3). */
    fun delete(albumId: Long) {
        viewModelScope.launch { account.first()?.let { repository.delete(it.id, albumId) } }
    }

    /** The launcher can pin an album's shortcut ("Add to home screen", SPEC §7.23). */
    val canPinShortcut: Boolean get() = shortcuts.pinSupported

    /** The album was opened: it becomes the launcher's first recent album (SPEC §7.23). */
    fun opened(albumId: Long) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val album = repository.albums(current.id).first().find { it.id == albumId } ?: return@launch
            shortcuts.opened(current, album)
        }
    }

    /** "Add to home screen": the launcher asks the user to place the album's shortcut (SPEC §7.23). */
    fun pinShortcut(albumId: Long) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val album = state.value.album(albumId) ?: return@launch
            shortcuts.pin(current, album)
        }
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
            // From the index: the list shown may not have an album created a moment ago yet.
            val name = repository.album(current.id, albumId).first()?.name ?: return@launch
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
