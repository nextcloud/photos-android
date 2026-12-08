/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.places.PlaceList
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.data.places.PlaceSource
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.PlaceCountry
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Collections › Places (SPEC §7.8 MP-2, as iOS `PlacesHome`). */
data class PlacesUiState(
    val loaded: Boolean = false,
    /** By country when the places have countries, else one group by count (iOS PL-1). */
    val groups: List<PlaceCountry> = emptyList(),
    val source: PlaceSource = PlaceSource.INDEX,
    /** The server has a places list (Photos with places on): Places has the Map / Grid switch, else only the map. */
    val serverPlaces: Boolean = false,
    val refreshing: Boolean = false,
    val failure: NetworkFailure? = null,
    val online: Boolean = true,
) {
    val isEmpty: Boolean get() = groups.all { it.places.isEmpty() }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlacesViewModel @Inject constructor(
    accounts: AccountRepository,
    private val places: PlaceRepository,
    features: ServerFeaturesRepository,
    network: NetworkMonitor,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val refreshing = MutableStateFlow(false)
    private val failure = MutableStateFlow<NetworkFailure?>(null)

    private val list = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else places.places(account.id)
    }

    private val serverPlaces = account.flatMapLatest { account ->
        if (account == null) flowOf(false) else features.observe(account.id).map { it?.places == true }
    }.distinctUntilChanged()

    val state: StateFlow<PlacesUiState> = combine(list, serverPlaces, refreshing, failure, network.online) {
            list: PlaceList?,
            server,
            refreshing,
            failure,
            online,
        ->
        PlacesUiState(
            loaded = list != null,
            groups = list?.let { Places.grouped(it.places) }.orEmpty(),
            source = list?.source ?: PlaceSource.INDEX,
            serverPlaces = server,
            refreshing = refreshing,
            failure = failure,
            online = online,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PlacesUiState())

    init {
        // Read the server's list when Places opens and when the account changes.
        viewModelScope.launch {
            account.filterNotNull().distinctUntilChangedBy { it.id }.collect { refresh() }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            refreshing.value = true
            failure.value = try {
                places.refresh(current)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Places failed", e)
                e.failure
            } finally {
                refreshing.value = false
            }
        }
    }

    private companion object {
        const val TAG = "Places"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
