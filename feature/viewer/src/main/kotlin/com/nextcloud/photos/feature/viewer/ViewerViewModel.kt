/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.exif.ExifRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.model.TimelineFilter
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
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
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class ViewerUiState(
    val account: Account? = null,
    /** The pager's context (VW-1): the timeline, newest first; stacks are one page (VW-6). */
    val fileIds: List<Long> = emptyList(),
    /** Copies of each stack leader, leader first (VW-6). */
    val stacks: Map<Long, List<Long>> = emptyMap(),
    val loaded: Boolean = false,
    val chromeVisible: Boolean = true,
    val infoVisible: Boolean = false,
    val deleted: PendingDelete? = null,
    /** False while the device has no network: only previews saved on the device show (SPEC §6.3). */
    val online: Boolean = true,
)

/** The info pane's camera details while they load from the server. */
sealed interface ExifState {
    data object Loading : ExifState

    data class Loaded(val exif: PhotoExif) : ExifState

    /** Offline or a server error: the pane shows what the index knows. */
    data object Failed : ExifState
}

/** The full-screen viewer (SPEC §7.2) over the timeline. */
@HiltViewModel(assistedFactory = ViewerViewModel.Factory::class)
class ViewerViewModel @AssistedInject constructor(
    @Assisted val initialFileId: Long,
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val outbox: Outbox,
    private val http: AccountHttp,
    private val exifRepository: ExifRepository,
    settings: SettingsRepository,
    network: NetworkMonitor,
) : ViewModel() {

    /** Creates the viewer for the photo it opens with; the pager starts there. */
    @AssistedFactory
    interface Factory {
        fun create(initialFileId: Long): ViewerViewModel
    }

    private val ui = MutableStateFlow(ViewerUiState())
    private val account = accounts.currentAccount

    private val stackSimilar = settings.settings.map { it.stackSimilar }.distinctUntilChanged()

    private val entries = combine(account, stackSimilar) { account, stack -> account to stack }
        .flatMapLatest { (account, stack) ->
            if (account == null) flowOf(null) else library.timeline(account.id, TimelineFilter.ALL, stack)
        }

    val state: StateFlow<ViewerUiState> = combine(ui, account, entries, network.online) {
            ui,
            account,
            entries,
            online,
        ->
        ui.copy(
            online = online,
            account = account,
            fileIds = entries.orEmpty().map { it.fileId },
            stacks = entries.orEmpty().filter { it.stackMembers.isNotEmpty() }.associate { it.fileId to it.allFileIds },
            loaded = entries != null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ViewerUiState())

    fun item(fileId: Long): kotlinx.coroutines.flow.Flow<MediaItem?> =
        account.flatMapLatest { if (it == null) flowOf(null) else library.item(it.id, fileId) }

    suspend fun httpClient(): OkHttpClient? = account.first()?.let { http.client(it) }

    suspend fun davUrl(item: MediaItem): String? = account.first()?.let { http.davUrl(it, item.path) }

    /** Camera details for the info pane, read from the server once per photo version (SPEC §7.4). */
    suspend fun exif(item: MediaItem): ExifState {
        val account = account.first() ?: return ExifState.Failed
        val result = runCatching { exifRepository.exif(account, item) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return result.fold(onSuccess = { ExifState.Loaded(it) }, onFailure = { ExifState.Failed })
    }

    /** The video half of a Live Photo, for playback on long press (SPEC §5.4). */
    suspend fun livePhotoVideo(item: MediaItem): MediaItem? {
        val peer = item.livePhotoPeer ?: return null
        val account = account.first() ?: return null
        return library.items(account.id, listOf(peer)).firstOrNull()
    }

    fun toggleChrome() = ui.value.let { ui.value = it.copy(chromeVisible = !it.chromeVisible) }

    fun showInfo(visible: Boolean) {
        ui.value = ui.value.copy(infoVisible = visible)
    }

    /** All copies of the stack [leaderId] heads, or just it. Favourite and delete act on all of them (TL-6). */
    private fun stackOf(leaderId: Long): List<Long> = state.value.stacks[leaderId] ?: listOf(leaderId)

    fun toggleFavorite(item: MediaItem, leaderId: Long = item.fileId) {
        val account = state.value.account ?: return
        viewModelScope.launch { outbox.setFavorite(account.id, stackOf(leaderId), !item.favorite) }
    }

    fun delete(leaderId: Long) {
        val account = state.value.account ?: return
        viewModelScope.launch {
            val pending = outbox.delete(account.id, stackOf(leaderId))
            ui.value = ui.value.copy(deleted = pending)
        }
    }

    fun undoDelete() {
        val pending = ui.value.deleted ?: return
        ui.value = ui.value.copy(deleted = null)
        viewModelScope.launch { outbox.undo(pending) }
    }

    fun dismissDeleted() {
        ui.value = ui.value.copy(deleted = null)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
