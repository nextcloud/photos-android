/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.data.memories.SlideshowMusicStore
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.films.YearInReview
import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The memories of the account (SPEC §7.12), for the Library's strip and the Memories screen. */
data class MemoriesUiState(
    val snapshot: MemoriesSnapshot = MemoriesSnapshot(),
    /** False until the first result arrived (no "No memories yet" flash). */
    val loaded: Boolean = false,
    /** The strip shows in the Library (Settings › Library › "Show memories", TL-3). */
    val showInLibrary: Boolean = true,
    /** Today, for the year in review's card around New Year; null before it is known. */
    val today: LocalDate? = null,
) {
    /**
     * The year whose review leads the Library's strip (as iOS): in December the year ending, in January the one just
     * ended, when it has a review.
     */
    val seasonalYear: Int?
        get() = today?.let(YearInReview::seasonalYear)?.takeIf { showInLibrary && it in snapshot.reviewYears }

    /**
     * The cards of the Library's strip: none while it is switched off; the seasonal year's recap gives way to its
     * review.
     */
    val strip: List<Memory>
        get() {
            if (!showInLibrary) return emptyList()
            val year = seasonalYear ?: return snapshot.strip
            return snapshot.strip.filterNot { it.kind == MemoryKind.YearRecap(year) }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MemoriesViewModel @Inject constructor(
    accounts: AccountRepository,
    memories: MemoriesRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    private val snapshot = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else memories.memories(account.id)
    }

    val state: StateFlow<MemoriesUiState> = combine(snapshot, settings.settings) { snapshot, settings ->
        MemoriesUiState(
            snapshot ?: MemoriesSnapshot(),
            loaded = snapshot != null,
            showInLibrary = settings.showMemories,
            today = LocalDate.now(clock.withZone(ZoneId.systemDefault())),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MemoriesUiState())

    /** "Hide memories" from the strip; Settings › Library brings them back. */
    fun hideFromLibrary() {
        viewModelScope.launch { settings.setShowMemories(false) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** One memory with its menu (ME-4). */
data class MemoryUiState(
    /** Null while loading, and once the memory is gone (another day, its photos deleted). */
    val memory: Memory? = null,
    val loaded: Boolean = false,
    val music: SlideshowMusic? = null,
    /** "Save as album" is running. */
    val saving: Boolean = false,
)

/** What a memory action did, for a message. */
sealed interface MemoryEvent {
    /** Saved as the album [name]; [notOwn] photos were left out (only own photos can be in albums). */
    data class Saved(val name: String, val notOwn: Int) : MemoryEvent

    data object SaveFailed : MemoryEvent

    data object MusicFailed : MemoryEvent
}

/** A memory and its "More" menu (ME-4): save as album, slideshow music. "Share as link…" is the app's quick share. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MemoryViewModel @Inject constructor(
    accounts: AccountRepository,
    private val memories: MemoriesRepository,
    private val musicStore: SlideshowMusicStore,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val id = MutableStateFlow<String?>(savedState[KEY_ID])
    private val account = accounts.currentAccount
    private val saving = MutableStateFlow(false)
    private val events = Channel<MemoryEvent>(Channel.BUFFERED)

    /** Messages of finished actions. */
    val event: Flow<MemoryEvent> = events.receiveAsFlow()

    private val memory = combine(account, id) { account, id -> account to id }.flatMapLatest { (account, id) ->
        if (account == null || id == null) flowOf(null) else memories.memory(account.id, id).map { Loaded(it) }
    }

    val state: StateFlow<MemoryUiState> = combine(memory, musicStore.music, saving) { memory, music, saving ->
        MemoryUiState(memory?.memory, loaded = memory != null, music = music, saving = saving)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MemoryUiState())

    fun setMemory(id: String) {
        savedState[KEY_ID] = id
        this.id.value = id
    }

    /** "Save as album" under [title] (made free with " (2)"…); [fallback] when the title is empty. */
    fun saveAsAlbum(title: String, fallback: String) {
        val memory = state.value.memory ?: return
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            try {
                val account = account.first() ?: return@launch
                val result = memories.saveAsAlbum(account.id, memory, title, fallback)
                events.send(MemoryEvent.Saved(result.name, result.notOwn))
            } catch (_: SQLiteException) {
                // The album is made in the index and sent by the outbox; a failure here is the database's.
                events.send(MemoryEvent.SaveFailed)
            } finally {
                saving.value = false
            }
        }
    }

    /** The audio file chosen in the system picker becomes the slideshow music. */
    fun chooseMusic(uri: Uri) {
        viewModelScope.launch { if (!musicStore.choose(uri)) events.send(MemoryEvent.MusicFailed) }
    }

    /** "No music". */
    fun clearMusic() {
        viewModelScope.launch { musicStore.clear() }
    }

    private data class Loaded(val memory: Memory?)

    private companion object {
        const val KEY_ID = "memory"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
