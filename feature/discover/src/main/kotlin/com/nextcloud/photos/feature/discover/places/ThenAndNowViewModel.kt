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
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.domain.places.LocatedItem
import com.nextcloud.photos.core.domain.places.ThenAndNow
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.model.MapArea
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

/** What the "Then and now" screens open: a spot, a year's photo in the viewer (paging through the year), an area. */
class ThenAndNowActions(
    val onOpenSpot: (String) -> Unit,
    val onOpenPhoto: (fileId: Long, area: MapArea) -> Unit,
    val onOpenArea: (MapArea) -> Unit,
)

/**
 * "Then and now" (SPEC §7.8, as iOS §15.6 TN-1, TN-3): every spot of the library photographed in several years, the
 * best first, with the ETags of the photos' previews.
 */
data class ThenAndNowUiState(
    val loaded: Boolean = false,
    val spots: List<ThenAndNowSpot> = emptyList(),
    val etags: Map<Long, String> = emptyMap(),
    /** The geotagged photos, for the spot around one photo (from the viewer). */
    val located: List<LocatedItem> = emptyList(),
) {
    /** The row in Places: one spot per place name (iOS: 12 at most). */
    val row: List<ThenAndNowSpot> get() = ThenAndNow.distinctPlaces(spots, ROW_LIMIT)

    /** A spot of the library, or the spot around a photo ([ThenAndNow.aroundId], the viewer's "Then and now"). */
    fun spot(id: String): ThenAndNowSpot? {
        val anchor = ThenAndNow.anchorOf(id) ?: return spots.firstOrNull { it.id == id }
        val item = located.firstOrNull { it.fileId == anchor } ?: return null
        return ThenAndNow.spotAround(item, located)
    }

    companion object {
        const val ROW_LIMIT = 12
    }
}

/** Finds the spots on the device from the index's GPS, off the main thread, whenever the geotagged photos change. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ThenAndNowViewModel @Inject constructor(accounts: AccountRepository, places: PlaceRepository) : ViewModel() {
    private val zone = ZoneId.systemDefault()

    val state: StateFlow<ThenAndNowUiState> = accounts.currentAccount
        .flatMapLatest { account -> if (account == null) flowOf(null) else places.located(account.id) }
        .map { located ->
            if (located == null) {
                ThenAndNowUiState(loaded = true)
            } else {
                ThenAndNowUiState(true, ThenAndNow.spots(located.items, zone), located.etags, located.items)
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ThenAndNowUiState())

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
