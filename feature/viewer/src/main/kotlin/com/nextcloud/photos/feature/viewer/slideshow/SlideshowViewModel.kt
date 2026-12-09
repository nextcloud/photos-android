/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.slideshow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.cast.CastDevice
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.data.cast.TvCast
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.data.memories.SlideshowMusicStore
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.Memory
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import okhttp3.OkHttpClient

/** A memory's slideshow (ME-4): the memory, its photos and videos in order, and the music. */
data class SlideshowUiState(
    val memory: Memory? = null,
    val items: List<MediaItem> = emptyList(),
    val music: SlideshowMusic? = null,
    /** False until the memory was looked up; true with a null [memory] when it is gone. */
    val loaded: Boolean = false,
)

/** The slideshow of the memory [memoryId] (ME-4). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = SlideshowViewModel.Factory::class)
class SlideshowViewModel @AssistedInject constructor(
    @Assisted private val memoryId: String,
    accounts: AccountRepository,
    memories: MemoriesRepository,
    private val library: LibraryRepository,
    private val http: AccountHttp,
    music: SlideshowMusicStore,
    private val cast: TvCast,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(memoryId: String): SlideshowViewModel
    }

    private val account = accounts.currentAccount

    private val content: Flow<Pair<Memory?, List<MediaItem>>?> = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(null)
        } else {
            memories.memory(account.id, memoryId)
                // The photos are looked up once per memory; a sync that changes nothing in it keeps the slideshow.
                .distinctUntilChanged { old, new -> old?.items == new?.items }
                .flatMapLatest { memory ->
                    flow<Pair<Memory?, List<MediaItem>>?> {
                        emit(memory to memory?.let { library.items(account.id, it.items) }.orEmpty())
                    }
                }
        }
    }

    val state: StateFlow<SlideshowUiState> = combine(content, music.music) { content, music ->
        SlideshowUiState(content?.first, content?.second.orEmpty(), music, loaded = content != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SlideshowUiState())

    suspend fun httpClient(): OkHttpClient? = account.first()?.let { http.client(it) }

    suspend fun davUrl(item: MediaItem): String? = account.first()?.let { http.davUrl(it, item.path) }

    /** "Show on TV" (SPEC §7.12, Chromecast in gplay): the slides follow on the TV. */
    val castState: StateFlow<CastState> = cast.state

    fun startCastDiscovery(): AutoCloseable = cast.startDiscovery()

    fun connectCast(device: CastDevice) = cast.connect(device)

    fun disconnectCast() = cast.disconnect()

    suspend fun showOnTv(item: MediaItem) {
        val account = account.first() ?: return
        // A slide the TV can't get leaves the last one there.
        val result = runCatching { cast.show(account, item) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
