/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.films.FilmScoreFiles
import com.nextcloud.photos.core.data.films.ThroughTheYearsBirthday
import com.nextcloud.photos.core.data.films.ThroughTheYearsRepository
import com.nextcloud.photos.core.data.films.ThroughTheYearsSettings
import com.nextcloud.photos.core.data.films.YearsPhoto
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.ThroughTheYears
import com.nextcloud.photos.core.domain.films.score
import com.nextcloud.photos.core.model.FilmStyle
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/** Where the film is: its faces being lined up, why there is none, or ready. */
sealed interface YearsPhase {
    data class Loading(val done: Int = 0, val total: Int = 0) : YearsPhase

    /** The server has no Recognize. */
    data object NoRecognize : YearsPhase

    /** Too few photos across time. */
    data object NotEnough : YearsPhase

    /** The person's photos could not be read. */
    data object Failed : YearsPhase

    data object Ready : YearsPhase
}

/** A face of the film: the photo, where its eyes are in the picture [eyesWidth] pixels wide that they were found in. */
data class YearsFrame(
    val pick: ThroughTheYears.Pick,
    val eyes: ThroughTheYears.Eyes,
    val eyesWidth: Int,
    val item: MediaItem,
)

/** A person's "Through the years" film (SPEC §8, as iOS `ThroughTheYearsModel`). */
data class YearsUiState(
    val person: String = "",
    val phase: YearsPhase = YearsPhase.Loading(),
    val frames: List<YearsFrame> = emptyList(),
    val period: ThroughTheYears.Period = ThroughTheYears.Period.MONTH,
    val speed: ThroughTheYears.Speed = ThroughTheYears.Speed.NORMAL,
    val birthday: ThroughTheYearsBirthday? = null,
    /** The calm style's music, made on the device. */
    val music: File? = null,
    /** The face lined up last while loading. */
    val latest: Bitmap? = null,
) {
    val plan: FilmPlan? get() = if (phase == YearsPhase.Ready) ThroughTheYears.plan(frames.size, speed) else null
    val first: LocalDate? get() = frames.firstOrNull()?.pick?.sample?.date
    val last: LocalDate? get() = frames.lastOrNull()?.pick?.sample?.date
}

/**
 * The film of a person (as iOS): Recognize's photos of them, the best of each period, each photo's face found and its
 * eyes kept (a period's next photo when the face is turned away), a few periods at a time in the order of the film.
 */
@HiltViewModel
class ThroughTheYearsViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val repository: ThroughTheYearsRepository,
    private val settings: ThroughTheYearsSettings,
    private val scores: FilmScoreFiles,
) : ViewModel() {
    private val mutableState = MutableStateFlow(YearsUiState())
    val state: StateFlow<YearsUiState> = mutableState.asStateFlow()
    private var loading: Job? = null

    init {
        viewModelScope.launch { settings.speed.collect { speed -> mutableState.update { it.copy(speed = speed) } } }
    }

    /** Lines up [person]'s faces, the pictures loaded through [pictures]; once per person. */
    fun load(person: String, pictures: FilmPictures, preparing: CoroutineDispatcher = Dispatchers.Default) {
        if (mutableState.value.person == person && loading != null) return
        mutableState.value = YearsUiState(person = person, speed = mutableState.value.speed)
        loading = viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            launch {
                repository.birthday(account.id, person).collect { birthday ->
                    mutableState.update { it.copy(birthday = birthday) }
                }
            }
            if (features.observeCurrent(account)?.recognize != true) {
                mutableState.update { it.copy(phase = YearsPhase.NoRecognize) }
                return@launch
            }
            val id = repository.person(account.id, person)?.id
            if (id == null) {
                mutableState.update { it.copy(phase = YearsPhase.Failed) }
                return@launch
            }
            val photos = repository.photos(account, id)
            val period = ThroughTheYears.period(photos.map { it.sample })
            val candidates = ThroughTheYears.candidates(photos.map { it.sample }, period)
            if (candidates.size < ThroughTheYears.MINIMUM_FRAMES) {
                mutableState.update { it.copy(phase = YearsPhase.NotEnough, period = period) }
                return@launch
            }
            val items = photos.associateBy({ it.sample.fileId }, YearsPhoto::item)
            val frames = lineUp(candidates, items, pictures, preparing)
            if (frames.size < ThroughTheYears.MINIMUM_FRAMES) {
                mutableState.update { it.copy(phase = YearsPhase.NotEnough, period = period) }
                return@launch
            }
            val music = scores.file(FilmStyle.CALM.score)
            mutableState.update {
                it.copy(phase = YearsPhase.Ready, frames = frames, period = period, music = music, latest = null)
            }
        }
    }

    /** The faces of the periods, a few at a time; a period whose faces cannot be lined up is left out. */
    private suspend fun lineUp(
        candidates: List<List<ThroughTheYears.Pick>>,
        items: Map<Long, MediaItem>,
        pictures: FilmPictures,
        preparing: CoroutineDispatcher,
    ): List<YearsFrame> {
        val total = candidates.size
        mutableState.update { it.copy(phase = YearsPhase.Loading(0, total)) }
        val found = sortedMapOf<Int, YearsFrame>()
        var done = 0
        for (chunk in candidates.indices.chunked(PARALLEL)) {
            val results = coroutineScope {
                chunk.map { index ->
                    async { index to frameOf(candidates[index], items, pictures, preparing) }
                }.awaitAll()
            }
            for ((index, result) in results) {
                done++
                result?.let { (frame, thumbnail) ->
                    found[index] = frame
                    mutableState.update { it.copy(latest = thumbnail) }
                }
                mutableState.update { it.copy(phase = YearsPhase.Loading(done, total)) }
            }
        }
        return found.values.toList()
    }

    /** The first of a period's photos whose face can be lined up, with a small aligned copy for the loading screen. */
    private suspend fun frameOf(
        options: List<ThroughTheYears.Pick>,
        items: Map<Long, MediaItem>,
        pictures: FilmPictures,
        preparing: CoroutineDispatcher,
    ): Pair<YearsFrame, Bitmap>? {
        for (pick in options) {
            val item = items[pick.sample.fileId] ?: continue
            lineUpOne(pick, item, pictures, preparing)?.let { return it }
        }
        return null
    }

    /** One photo's frame; null when its picture cannot be loaded or its face cannot be lined up. */
    private suspend fun lineUpOne(
        pick: ThroughTheYears.Pick,
        item: MediaItem,
        pictures: FilmPictures,
        preparing: CoroutineDispatcher,
    ): Pair<YearsFrame, Bitmap>? {
        val bitmap = pictures.load(item, SOURCE_PIXELS) ?: return null
        return withContext(preparing) {
            YearsFaces.eyes(bitmap, pick.sample.face)?.let { eyes ->
                YearsFrame(pick, eyes, bitmap.width, item) to YearsFaces.frame(bitmap, eyes, bitmap.width, THUMBNAIL)
            }
        }
    }

    fun setSpeed(speed: ThroughTheYears.Speed) {
        mutableState.update { it.copy(speed = speed) }
        viewModelScope.launch { settings.setSpeed(speed) }
    }

    /** Keeps [date] as the person's birthday on this device; null forgets it. */
    fun setBirthday(date: LocalDate?) {
        val person = mutableState.value.person
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            settings.setBirthday(account.id, person, date)
        }
    }

    companion object {
        /** The pictures faces are found in and frames drawn from (as iOS: 1600 px). */
        const val SOURCE_PIXELS = 1600

        /** Periods looked at at the same time. */
        private const val PARALLEL = 4

        /** The aligned face shown while loading. */
        private const val THUMBNAIL = 360
    }
}
