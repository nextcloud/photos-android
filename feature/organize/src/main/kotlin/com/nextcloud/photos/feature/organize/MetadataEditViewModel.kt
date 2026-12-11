/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.organize.MetadataEditor
import com.nextcloud.photos.core.data.places.PlaceNameLookup
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.domain.places.KnownPlace
import com.nextcloud.photos.core.domain.places.KnownPlaces
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.MetadataEditResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.inject.Inject

/**
 * Changes the date and time or the place of some photos (SPEC §7.16 metadata editing and batch changes, as iOS
 * `BatchFixSheet`): every change is previewed, Apply shows progress, then what changed, what was skipped and why, and
 * Undo.
 */
@HiltViewModel
class MetadataEditViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val editor: MetadataEditor,
    private val places: PlaceRepository,
    private val placeLookup: PlaceNameLookup,
) : ViewModel() {
    private val ui = MutableStateFlow(MetadataEditUiState())
    val state: StateFlow<MetadataEditUiState> = ui.asStateFlow()
    private var loading: Job? = null
    private var opened: List<Long>? = null
    private var placeSearching: Job? = null

    /** Opens the sheet for [fileIds] (stacks with all their copies) on [mode]. */
    fun open(fileIds: List<Long>, mode: MetadataEditMode) {
        // Opened again for the same photos while it was left mid-way (rotation, Cancel): the form stays. After a
        // change was applied, it starts again with what the photos are now.
        val state = ui.value
        val midWay = state.result == null && state.progress == null
        if (opened == fileIds && state.mode == mode && midWay) return
        opened = fileIds
        ui.value = MetadataEditUiState(mode = mode, placeSearch = PlaceSearch(online = placeLookup.available))
        loading?.cancel()
        loading = viewModelScope.launch {
            val account = account() ?: return@launch
            val intoFiles = editor.writesIntoFiles(account)
            val photos = editor.photos(account, fileIds)
                .map { (item, photo) -> EditablePhoto(item, photo, editor.problem(item, account, intoFiles)) }
                .sortedBy { it.photo.capture(ui.value.deviceZone).instant }
            ui.update { state ->
                val firstWall = photos.firstOrNull()?.photo?.wallClock(state.deviceZone)
                state.copy(
                    loaded = true,
                    photos = photos,
                    writesIntoFiles = intoFiles,
                    date = state.date.copy(
                        first = firstWall?.let {
                            LocalDateTime.ofEpochSecond(it, 0, ZoneOffset.UTC)
                        },
                    ),
                )
            }
        }
    }

    fun setMode(mode: MetadataEditMode) = ui.update { it.copy(mode = mode) }

    fun setDate(form: DateForm) = ui.update { it.copy(date = form) }

    fun setPlace(form: PlaceForm) = ui.update { it.copy(place = form) }

    /** Typed into "Search for a place": the library's places that match, at once and offline. */
    fun setPlaceQuery(query: String) {
        ui.update {
            it.copy(
                placeSearch = it.placeSearch.copy(
                    query = query,
                    found = emptyList(),
                    nothingFound = false,
                    failed = false,
                    searching = false,
                ),
            )
        }
        placeSearching?.cancel()
        placeSearching = viewModelScope.launch {
            val account = account() ?: return@launch
            val known = if (query.isBlank()) {
                emptyList()
            } else {
                places.knownPlaces(account.id, query).map {
                    it.toResult()
                }
            }
            ui.update { it.copy(placeSearch = it.placeSearch.copy(known = known)) }
        }
    }

    /** Search (the keyboard's search key): asks the device's location service for the typed text too. */
    fun searchPlace() {
        val search = ui.value.placeSearch
        val query = search.query.trim()
        if (query.isEmpty() || !search.online || search.searching) return
        ui.update { it.copy(placeSearch = it.placeSearch.copy(searching = true, failed = false, nothingFound = false)) }
        placeSearching?.cancel()
        placeSearching = viewModelScope.launch {
            val account = account()
            val known = account?.let { places.knownPlaces(it.id, query).map { place -> place.toResult() } }.orEmpty()
            val found = try {
                placeLookup.find(query, KnownPlaces.LIMIT).map {
                    PlaceResult(it.name, it.coordinate.latitude, it.coordinate.longitude, detail = it.detail)
                }
            } catch (e: IOException) {
                PhotosLog.d(TAG, "Place search failed", e)
                null
            }
            ui.update {
                it.copy(
                    placeSearch = it.placeSearch.copy(
                        known = known,
                        found = found.orEmpty(),
                        searching = false,
                        failed = found == null,
                        nothingFound = found != null && found.isEmpty() && known.isEmpty(),
                    ),
                )
            }
        }
    }

    /** A found place: the pin goes there; the list closes. */
    fun choosePlace(result: PlaceResult) {
        placeSearching?.cancel()
        ui.update {
            it.copy(
                place = it.place.copy(latitude = result.latitude, longitude = result.longitude, remove = false),
                placeSearch = PlaceSearch(query = result.name, online = it.placeSearch.online),
            )
        }
    }

    fun apply() {
        val state = ui.value
        val edits = state.edits
        if (edits.isEmpty() || state.progress != null || state.result != null) return
        ui.update { it.copy(progress = EditProgress(0, edits.size)) }
        viewModelScope.launch {
            val account = account() ?: return@launch
            val result = editor.apply(account, edits) { done, total ->
                ui.update { it.copy(progress = EditProgress(done, total)) }
            }
            // Photos skipped before Apply are named in the result too.
            val skipped = state.photos.filter { it.problem != null }
            ui.update { it.copy(progress = null, result = result.withSkipped(skipped)) }
        }
    }

    /** Puts back what Apply changed; [onDone] closes the sheet. */
    fun undo(onDone: () -> Unit) {
        val result = ui.value.result ?: return
        if (result.undo.isEmpty() || ui.value.undoing) return
        ui.update { it.copy(undoing = true) }
        viewModelScope.launch {
            account()?.let { editor.apply(it, result.undo) }
            ui.update { it.copy(undoing = false) }
            onDone()
        }
    }

    private suspend fun account(): Account? = accounts.currentAccount.first()

    private fun KnownPlace.toResult() = PlaceResult(
        name = name,
        latitude = coordinate.latitude,
        longitude = coordinate.longitude,
        countryCode = countryCode,
        photos = count,
    )

    private companion object {
        const val TAG = "MetadataEdit"
    }

    private fun MetadataEditResult.withSkipped(photos: List<EditablePhoto>): MetadataEditResult {
        val named = problems.map { it.first }.toSet()
        return copy(
            problems = problems + photos.filter { it.item.name !in named }.map { it.item.name to it.problem!! },
        )
    }
}
