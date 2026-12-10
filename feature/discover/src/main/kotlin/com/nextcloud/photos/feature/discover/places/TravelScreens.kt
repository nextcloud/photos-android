/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.TravelHistory
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.feature.discover.R
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToLong

/** The travel map (TG-2), or its countries (TG-3) with [countries]. */
@Composable
fun TravelRoute(
    surface: TravelMapSurface,
    covers: PlaceCovers,
    countries: Boolean,
    onOpenArea: (MapArea) -> Unit,
    onOpenCountries: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TravelViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (countries) {
        CountriesScreen(state, onBack, modifier)
    } else {
        TravelScreen(
            state,
            surface,
            covers,
            TravelActions(viewModel::setYear, viewModel::pick, onOpenArea, onOpenCountries),
            onBack,
            modifier,
        )
    }
}

/** "37 countries · 412,000 km" (miles where the locale uses them). */
@Composable
fun travelStatsLine(stats: TravelHistory.Stats, locale: Locale = Locale.getDefault()): String {
    val countries = pluralStringResource(R.plurals.travel_countries, stats.countries, stats.countries)
    val miles = locale.country in MILE_COUNTRIES
    val amount = NumberFormat.getIntegerInstance(locale)
        .format((stats.distance / if (miles) METRES_PER_MILE else METRES_PER_KILOMETRE).roundToLong())
    val distance = stringResource(if (miles) R.string.travel_miles else R.string.travel_kilometres, amount)
    return stringResource(R.string.travel_stats, countries, distance)
}

/** The Travel card at the top of Places, with the stats line. */
@Composable
fun TravelCard(state: TravelUiState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val stats = state.history?.stats() ?: return
    if (stats.places == 0) return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().clip(
            MaterialTheme.shapes.medium,
        ).clickable(role = Role.Button, onClick = onOpen),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.padding(end = 16.dp).size(32.dp))
            Column {
                Text(stringResource(R.string.travel_title), style = MaterialTheme.typography.titleMedium)
                Text(travelStatsLine(stats), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * The travel map (TG-2, as iOS's travel globe on a flat map): the trips' legs, each pair of places once (wider the
 * more trips used it, brighter the more recently), the picked trip in white on top; places as photo markers (the 40
 * with most photos) or dots, home as a house; a panel with the year, the stats line and the trips newest first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelScreen(
    state: TravelUiState,
    surface: TravelMapSurface,
    covers: PlaceCovers,
    actions: TravelActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.travel_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.places_back))
                    }
                },
                actions = {
                    YearMenu(state, actions.onYear)
                    IconButton(onClick = actions.onCountries) {
                        Icon(Icons.Outlined.Flag, stringResource(R.string.travel_countries_title))
                    }
                },
            )
        },
    ) { padding ->
        val history = state.history
        if (state.isEmpty || history == null) {
            if (state.loaded) {
                StateMessage(
                    icon = Icons.Outlined.Public,
                    title = stringResource(R.string.travel_empty_title),
                    message = stringResource(R.string.travel_empty_message),
                    modifier = Modifier.padding(padding),
                )
            }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            TravelMap(state, history, surface, covers, actions, Modifier.fillMaxWidth().weight(1f))
            TravelPanel(state, history, covers, actions, Modifier.fillMaxWidth().fillMaxHeight(PANEL_HEIGHT))
        }
    }
}

@Composable
private fun YearMenu(state: TravelUiState, onYear: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.CalendarMonth, stringResource(R.string.travel_year))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.travel_all_years)) },
                onClick = {
                    open = false
                    onYear(null)
                },
            )
            state.history?.years.orEmpty().forEach { year ->
                DropdownMenuItem(
                    text = { Text(year.toString()) },
                    onClick = {
                        open = false
                        onYear(year)
                    },
                )
            }
        }
    }
}

@Composable
private fun TravelMap(
    state: TravelUiState,
    history: TravelHistory,
    surface: TravelMapSurface,
    covers: PlaceCovers,
    actions: TravelActions,
    modifier: Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val legs = state.legs
    val newest = legs.maxOfOrNull { it.latest } ?: 0
    val oldest = legs.minOfOrNull { it.latest } ?: 0
    val picked = state.trips.firstOrNull { it.id == state.trip }
    val lines = legs.map { leg ->
        val recency = if (newest == oldest) 1f else (leg.latest - oldest).toFloat() / (newest - oldest)
        TravelLine(
            points = history.places[leg.from].coordinate.greatCircle(history.places[leg.to].coordinate),
            width = (LINE_WIDTH + leg.count).coerceAtMost(MAX_LINE_WIDTH),
            color = primary.copy(alpha = MIN_ALPHA + (1 - MIN_ALPHA) * recency),
        )
    } + picked?.path.orEmpty().zipWithNext { a, b ->
        TravelLine(a.greatCircle(b), PICKED_WIDTH, Color.White)
    }
    val places = state.places
    val withPhotos = places.take(PHOTO_MARKERS).map { it.id }.toSet()
    val markers = places.map { TravelMarker(it.id.toString(), it.coordinate) }
    val focus = picked?.path ?: places.map { it.coordinate }.takeIf { state.year != null }
    surface.Map(modifier, lines, markers, focus, PaddingValues(0.dp)) { marker, placed ->
        val place = history.places[marker.key.toInt()]
        PlaceMarker(
            place = place,
            home = place.id == history.home,
            photo = place.id in withPhotos,
            etag = state.etags[place.cover].orEmpty(),
            covers = covers,
            onOpen = { actions.onOpenArea(TravelAreas.place(place, state.year)) },
            modifier = placed,
        )
    }
}

@Composable
private fun PlaceMarker(
    place: TravelHistory.Place,
    home: Boolean,
    photo: Boolean,
    etag: String,
    covers: PlaceCovers,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val name = place.name ?: stringResource(R.string.then_and_now_this_place)
    val tappable = modifier.semantics { contentDescription = name }.clickable(role = Role.Button, onClick = onOpen)
    when {
        home -> Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = tappable) {
            Icon(
                Icons.Outlined.Home,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(6.dp).size(20.dp),
            )
        }

        photo -> Box(
            tappable.size(PHOTO_MARKER.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape),
        ) {
            covers.Cover(place.cover, etag, null, Modifier.fillMaxSize())
        }

        else -> Box(
            tappable.size(DOT.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                .border(1.dp, Color.White, CircleShape),
        )
    }
}

@Composable
private fun TravelPanel(
    state: TravelUiState,
    history: TravelHistory,
    covers: PlaceCovers,
    actions: TravelActions,
    modifier: Modifier,
) {
    val stats = state.stats ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        state.year?.toString() ?: stringResource(R.string.travel_all_years),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(travelStatsLine(stats), style = MaterialTheme.typography.bodyMedium)
                    if (state.trips.isEmpty()) {
                        Text(
                            stringResource(R.string.travel_no_trips),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            items(state.trips, key = { it.id }) { trip ->
                TripRow(trip, history, state, covers, actions)
            }
        }
    }
}

@Composable
private fun TripRow(
    trip: TravelHistory.Trip,
    history: TravelHistory,
    state: TravelUiState,
    covers: PlaceCovers,
    actions: TravelActions,
) {
    val picked = trip.id == state.trip
    val names = trip.placeNames.take(2).joinToString(" & ").ifEmpty { stringResource(R.string.then_and_now_this_place) }
    val formatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val zone = remember { ZoneId.systemDefault() }
    val start = formatter.format(Instant.ofEpochSecond(trip.start).atZone(zone))
    ListItem(
        headlineContent = { Text(names, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(pluralStringResource(R.plurals.travel_trip_line, trip.itemCount, start, trip.itemCount))
        },
        leadingContent = {
            Box(Modifier.size(TRIP_COVER.dp).clip(MaterialTheme.shapes.small)) {
                covers.Cover(trip.cover, state.etags[trip.cover].orEmpty(), null, Modifier.fillMaxSize())
            }
        },
        trailingContent = if (picked) {
            {
                TextButton(onClick = { actions.onOpenArea(TravelAreas.trip(history, trip)) }) {
                    Text(stringResource(R.string.travel_trip_photos))
                }
            }
        } else {
            null
        },
        tonalElevation = if (picked) 4.dp else 0.dp,
        modifier = Modifier.clickable(role = Role.Button) { actions.onPickTrip(if (picked) null else trip.id) },
    )
}

/** The countries (TG-3): how many, the share of the world's 195, and each with its flag, years and photos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountriesScreen(state: TravelUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val countries = state.history?.countries(state.year).orEmpty()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.travel_countries_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.places_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "count") {
                val share = (TravelHistory.worldShare(countries.size) * PERCENT).roundToLong()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        pluralStringResource(R.plurals.travel_countries, countries.size, countries.size),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        stringResource(R.string.travel_world_share, share),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(countries, key = { it.code }) { country ->
                ListItem(
                    leadingContent = {
                        Text(TravelHistory.flag(country.code).orEmpty(), style = MaterialTheme.typography.headlineSmall)
                    },
                    headlineContent = { Text(Places.countryName(country.code)) },
                    supportingContent = {
                        val years = country.years.let {
                            if (it.size >
                                1
                            ) {
                                "${it.first()}–${it.last()}"
                            } else {
                                "${it.first()}"
                            }
                        }
                        Text(
                            pluralStringResource(
                                R.plurals.travel_country_line,
                                country.itemCount,
                                years,
                                country.itemCount,
                            ),
                        )
                    },
                )
            }
        }
    }
}

/** Points along the great circle from this coordinate to [other] (longitudes continuous, also across ±180°). */
fun GeoCoordinate.greatCircle(other: GeoCoordinate, segments: Int = SEGMENTS): List<GeoCoordinate> {
    val phi1 = Math.toRadians(latitude)
    val lambda1 = Math.toRadians(longitude)
    val phi2 = Math.toRadians(other.latitude)
    val lambda2 = Math.toRadians(other.longitude)
    val angle = distance(other) / GeoCoordinate.EARTH_RADIUS
    if (angle < MIN_ANGLE) return listOf(this, other)
    val points = mutableListOf<GeoCoordinate>()
    var previous = longitude
    for (step in 0..segments) {
        val fraction = step.toDouble() / segments
        val a = kotlin.math.sin((1 - fraction) * angle) / kotlin.math.sin(angle)
        val b = kotlin.math.sin(fraction * angle) / kotlin.math.sin(angle)
        val x =
            a * kotlin.math.cos(phi1) * kotlin.math.cos(lambda1) + b * kotlin.math.cos(phi2) * kotlin.math.cos(lambda2)
        val y =
            a * kotlin.math.cos(phi1) * kotlin.math.sin(lambda1) + b * kotlin.math.cos(phi2) * kotlin.math.sin(lambda2)
        val z = a * kotlin.math.sin(phi1) + b * kotlin.math.sin(phi2)
        val lat = Math.toDegrees(kotlin.math.atan2(z, kotlin.math.sqrt(x * x + y * y)))
        var lon = Math.toDegrees(kotlin.math.atan2(y, x))
        while (lon - previous > HALF_TURN) lon -= FULL_TURN
        while (previous - lon > HALF_TURN) lon += FULL_TURN
        previous = lon
        points += GeoCoordinate(lat, lon)
    }
    return points
}

private val MILE_COUNTRIES = setOf("US", "GB", "LR", "MM")
private const val METRES_PER_MILE = 1609.344
private const val METRES_PER_KILOMETRE = 1000.0
private const val PANEL_HEIGHT = 0.42f
private const val LINE_WIDTH = 1.5f
private const val MAX_LINE_WIDTH = 6f
private const val PICKED_WIDTH = 4f
private const val MIN_ALPHA = 0.35f
private const val PHOTO_MARKERS = 40
private const val PHOTO_MARKER = 36
private const val DOT = 10
private const val TRIP_COVER = 48
private const val PERCENT = 100
private const val SEGMENTS = 48
private const val MIN_ANGLE = 1e-9
private const val HALF_TURN = 180.0
private const val FULL_TURN = 360.0
