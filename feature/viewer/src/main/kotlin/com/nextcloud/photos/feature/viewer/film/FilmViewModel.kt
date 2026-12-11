/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.films.AudioRhythm
import com.nextcloud.photos.core.data.films.FilmChoiceStore
import com.nextcloud.photos.core.data.films.FilmScoreFiles
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.data.memories.SlideshowMusicStore
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.FilmRhythm
import com.nextcloud.photos.core.domain.films.FilmScore
import com.nextcloud.photos.core.domain.films.filmShot
import com.nextcloud.photos.core.domain.films.score
import com.nextcloud.photos.core.domain.films.steadyRhythm
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.feature.viewer.LiveMotion
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.time.ZoneId

/**
 * A memory's film (SPEC §8): the memory, its plan in the chosen style, the items of the plan's shots (same order),
 * the choice of style and music, the user's own music (offered in the menu) and the music file that plays.
 */
data class FilmUiState(
    val memory: Memory? = null,
    val plan: FilmPlan? = null,
    val items: List<MediaItem> = emptyList(),
    val choice: FilmChoice = FilmChoice.standard(hasOwnMusic = false),
    val ownMusic: SlideshowMusic? = null,
    val music: File? = null,
    /** After a change of style: the film goes on from this picture. */
    val resumeAt: Long? = null,
    /** False until the memory was looked up; true with a null [memory] when it is gone. */
    val loaded: Boolean = false,
)

/** The film of the memory [memoryId] (SPEC §8, as iOS `MemoryFilmModel`/`FilmMaking`). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = FilmViewModel.Factory::class)
@Suppress("LongParameterList") // the memory, its pictures, music and motion
class FilmViewModel @AssistedInject constructor(
    @Assisted private val memoryId: String,
    accounts: AccountRepository,
    private val memories: MemoriesRepository,
    private val library: LibraryRepository,
    private val http: AccountHttp,
    music: SlideshowMusicStore,
    private val choices: FilmChoiceStore,
    private val scores: FilmScoreFiles,
    private val rhythms: AudioRhythm,
    private val probes: MediaProbes,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(memoryId: String): FilmViewModel
    }

    private val account = accounts.currentAccount
    private val chosen = MutableStateFlow<Pair<FilmChoice, Long?>?>(null)

    val state: StateFlow<FilmUiState> = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(FilmUiState(loaded = true))
        } else {
            combine(
                // A sync that changes nothing in the memory keeps the film.
                memories.memory(account.id, memoryId).distinctUntilChanged { old, new -> old?.items == new?.items },
                music.music,
                chosen,
            ) { memory, own, chosen -> Triple(memory, own, chosen) }
                .mapLatest { (memory, own, chosen) -> make(account, memory, own, chosen?.first, chosen?.second) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FilmUiState())

    /** A new style or music (the film's menu): remembered for this memory; the film goes on from [atFileId]. */
    fun choose(choice: FilmChoice, atFileId: Long?) {
        viewModelScope.launch { choices.save(memoryId, choice) }
        chosen.value = choice to atFileId
    }

    suspend fun httpClient(): OkHttpClient? = account.first()?.let { http.client(it) }

    suspend fun davUrl(item: MediaItem): String? = account.first()?.let { http.davUrl(it, item.path) }

    /**
     * Where a Live Photo's motion plays from (as the viewer): its motion file, or the photo itself with the video's
     * bytes in it (an Android motion photo); null when it has none.
     */
    suspend fun motion(item: MediaItem): LiveMotion? {
        val account = account.first() ?: return null
        val peer = item.livePhotoPeer
        return if (peer != null) {
            library.items(account.id, listOf(peer)).firstOrNull()
                ?.let { video -> LiveMotion(http.davUrl(account, video.path), clip = null) }
        } else {
            probes.motionVideo(account, item)?.let { clip -> LiveMotion(http.davUrl(account, item.path), clip) }
        }
    }

    private suspend fun make(
        account: Account,
        memory: Memory?,
        own: SlideshowMusic?,
        chosen: FilmChoice?,
        resumeAt: Long?,
    ): FilmUiState {
        if (memory == null) return FilmUiState(loaded = true)
        val zone = ZoneId.systemDefault()
        // The memory's photos as the timeline shows them (archived ones left out), oldest first.
        val entries = memories.timeline(account.id, memoryId, zone).first()
        val items = library.items(account.id, entries.map { it.fileId }).associateBy { it.fileId }
        val shots = entries.mapNotNull { entry ->
            val item = items[entry.fileId]?.takeUnless { it.isLivePhotoVideo } ?: return@mapNotNull null
            // Live Photos (a motion file beside them) and Android motion photos (the video in the JPEG) move.
            val hasMotion = item.livePhotoPeer != null || entry.isMotionPhoto
            item.filmShot(CaptureTime.localDate(entry, zone), entry.durationMs, hasMotion)
        }
        val choice = chosen ?: choices.choice(memoryId, hasOwnMusic = own != null)
        val (file, rhythm) = soundtrack(choice, own)
        val plan = FilmPlan.of(
            shots = shots,
            cover = memory.cover,
            rhythm = rhythm,
            flights = memory.kind is MemoryKind.Trip,
            style = choice.style,
        )
        return FilmUiState(
            memory = memory,
            plan = plan,
            items = plan.shots.mapNotNull { items[it.fileId] },
            choice = choice,
            ownMusic = own,
            music = file,
            resumeAt = resumeAt,
            loaded = true,
        )
    }

    /** The music of a choice and the rhythm the film is cut to (as iOS `FilmMaking.soundtrack`). */
    private suspend fun soundtrack(choice: FilmChoice, own: SlideshowMusic?): Pair<File?, FilmRhythm> {
        val steady = choice.style.steadyRhythm
        return when (choice.soundtrack) {
            FilmSoundtrack.STYLE -> {
                val mood = choice.style.score
                scores.file(mood)?.let { it to FilmScore(mood).rhythm } ?: (null to steady)
            }

            FilmSoundtrack.MINE -> own?.file?.let { it to (rhythms.rhythm(it) ?: steady) } ?: (null to steady)

            FilmSoundtrack.NONE -> null to steady
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
