/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.places.CountryLookup
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.TravelHistory
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.model.MapSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.cos

/** What the travel map does. */
class TravelActions(
    val onYear: (Int?) -> Unit = {},
    val onPickTrip: (Int?) -> Unit = {},
    /** Opens the photos of an area (a place's, a trip's) in the area grid. */
    val onOpenArea: (MapArea) -> Unit = {},
    val onCountries: () -> Unit = {},
)

/**
 * The travel map (SPEC §7.8, as iOS §15.6 TG-1, TG-2): the travel history of the library's geotagged photos, the year
 * shown (null: all years) and the trip picked.
 */
data class TravelUiState(
    val loaded: Boolean = false,
    val history: TravelHistory? = null,
    val etags: Map<Long, String> = emptyMap(),
    val year: Int? = null,
    val trip: Int? = null,
    val lookup: CountryLookupState = CountryLookupState(),
) {
    val stats: TravelHistory.Stats? get() = history?.stats(year)
    val trips: List<TravelHistory.Trip> get() = history?.trips(year).orEmpty().sortedByDescending { it.start }
    val places: List<TravelHistory.Place> get() = history?.places(year).orEmpty()
    val legs: List<TravelHistory.Leg> get() = history?.legs(year).orEmpty()
    val isEmpty: Boolean get() = loaded && history?.visits.isNullOrEmpty()
}

/** Where a place's, a trip's or a country's photos are: a map area with the time range, for the area grid. */
object TravelAreas {
    private const val METRES_PER_DEGREE = 111_195.0
    private const val MIN_SCALE = 1e-3

    /** A country's photos (TG-3, as iOS `items(inCountry:year:)`), of [year] when one is given. */
    fun country(code: String, year: Int?, zone: ZoneId = ZoneId.systemDefault()): MapSelection.OfCountry {
        val range = years(year, zone)
        return MapSelection.OfCountry(code, range?.first, range?.second)
    }

    /** The area of a place: [TravelHistory.PLACE_RADIUS] around it, in [year] when one is given. */
    fun place(place: TravelHistory.Place, year: Int?, zone: ZoneId = ZoneId.systemDefault()): MapArea =
        around(listOf(place.coordinate), TravelHistory.PLACE_RADIUS, years(year, zone))

    /** The area of a trip: around its visits, from its start to its end. */
    fun trip(history: TravelHistory, trip: TravelHistory.Trip): MapArea = around(
        trip.visits.map { history.visits[it].coordinate },
        TravelHistory.VISIT_RADIUS,
        trip.start to trip.end + 1,
    )

    private fun years(year: Int?, zone: ZoneId): Pair<Long, Long>? = year?.let {
        LocalDate.of(it, 1, 1).atStartOfDay(zone).toEpochSecond() to
            LocalDate.of(it + 1, 1, 1).atStartOfDay(zone).toEpochSecond()
    }

    private fun around(points: List<GeoCoordinate>, radius: Double, time: Pair<Long, Long>?): MapArea {
        val latitude = radius / METRES_PER_DEGREE
        val south = points.minOf { it.latitude } - latitude
        val north = points.maxOf { it.latitude } + latitude
        val scale = cos(
            Math.toRadians(maxOf(kotlin.math.abs(south), kotlin.math.abs(north)).coerceAtMost(MAX_LATITUDE)),
        )
            .coerceAtLeast(MIN_SCALE)
        val longitude = latitude / scale
        // Trips across the antimeridian keep it simple: the whole range of longitudes then.
        val west = points.minOf { it.longitude } - longitude
        val east = points.maxOf { it.longitude } + longitude
        val wide = east - west >= FULL_TURN
        return MapArea(
            west = if (wide) -HALF_TURN else wrap(west),
            south = south.coerceAtLeast(-MAX_LATITUDE),
            east = if (wide) HALF_TURN else wrap(east),
            north = north.coerceAtMost(MAX_LATITUDE),
            from = time?.first,
            to = time?.second,
        )
    }

    private fun wrap(longitude: Double): Double = when {
        longitude > HALF_TURN -> longitude - FULL_TURN
        longitude < -HALF_TURN -> longitude + FULL_TURN
        else -> longitude
    }

    private const val MAX_LATITUDE = 90.0
    private const val HALF_TURN = 180.0
    private const val FULL_TURN = 360.0
}

/**
 * Looking up countries of places the server has none for (TG-3, as iOS): offered where the device has a location
 * service; [missing] places have none; [allowed] once the user asked, [running] while it asks.
 */
data class CountryLookupState(
    val available: Boolean = false,
    val allowed: Boolean = false,
    val running: Boolean = false,
    val missing: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TravelViewModel @Inject constructor(
    accounts: AccountRepository,
    places: PlaceRepository,
    private val savedState: SavedStateHandle,
    private val lookup: CountryLookup,
) : ViewModel() {
    private val zone = ZoneId.systemDefault()
    private val year = MutableStateFlow(savedState.get<Int>(KEY_YEAR))
    private val trip = MutableStateFlow<Int?>(null)

    private val built = accounts.currentAccount
        .flatMapLatest { account -> if (account == null) flowOf(null) else places.located(account.id) }
        .map { located -> located?.let { TravelHistory.of(it.items, zone) to it.etags } }
        .flowOn(Dispatchers.Default)

    /** The history with the countries looked up on this device for places the server has none for. */
    private val history = combine(built, lookup.codes) { built, _ ->
        built?.let { (history, etags) -> withLookedUp(history) to etags }
    }.flowOn(Dispatchers.Default)

    private val lookupState = combine(lookup.allowed, lookup.running) { allowed, running ->
        CountryLookupState(available = lookup.available, allowed = allowed, running = running)
    }

    val state: StateFlow<TravelUiState> = combine(history, year, trip, lookupState) { built, year, trip, lookup ->
        TravelUiState(
            loaded = true,
            history = built?.first,
            etags = built?.second.orEmpty(),
            year = year,
            trip = trip,
            lookup = lookup.copy(missing = built?.first?.placesWithoutCountry?.size ?: 0),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TravelUiState())

    private var lookupJob: Job? = null

    /** "Look up countries": the user allows it (from now on whenever Countries opens) and it runs. */
    fun lookUpCountries() {
        lookup.allow()
        lookUpIfAllowed()
    }

    /** Countries opened: the lookup runs when the user allowed it before (as iOS). */
    fun lookUpIfAllowed() {
        if (!lookup.allowed.value || lookupJob?.isActive == true) return
        lookupJob = viewModelScope.launch {
            val history = state.first { it.history != null }.history ?: return@launch
            lookup.lookUp(history.placesWithoutCountry.map { it.coordinate })
        }
    }

    private fun withLookedUp(history: TravelHistory): TravelHistory {
        val codes = history.placesWithoutCountry.mapNotNull { place ->
            lookup.code(place.coordinate)?.let { place.id to it }
        }
        return if (codes.isEmpty()) history else history.assigningCountries(codes.toMap())
    }

    /** Shows [year] (null: all years). */
    fun setYear(year: Int?) {
        this.year.value = year
        savedState[KEY_YEAR] = year
        trip.value = null
    }

    /** Picks a trip (its id) or none. */
    fun pick(trip: Int?) {
        this.trip.value = trip
    }

    private companion object {
        const val KEY_YEAR = "travel_year"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
