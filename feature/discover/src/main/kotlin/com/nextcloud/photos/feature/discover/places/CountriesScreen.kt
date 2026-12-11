/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextcloud.photos.core.domain.places.TravelHistory
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.feature.discover.R
import kotlin.math.roundToLong

/** A continent's name and its countries, sorted by their names. */
private class ContinentGroup(val name: String, val countries: List<String>)

/** The two views of the countries (as iOS): the visited ones by continent, and every flag of the world. */
private enum class CountriesView { VISITED, SCRATCH_MAP }

/**
 * The countries (TG-3, as iOS `CountriesScreen`): how many and the share of the world's 195 as a ring, then either
 * the visited countries by continent (most visited continent first; a country opens its photos) or the "scratch map",
 * every country's flag by continent, the visited ones in colour.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountriesScreen(
    state: TravelUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCountry: (String) -> Unit = {},
    onLookUp: () -> Unit = {},
) {
    val countries = state.history?.countries(state.year).orEmpty()
    val locale = LocalConfiguration.current.locales[0]
    val other = stringResource(R.string.travel_continent_other)
    val names = CountryRegions.Continent.entries.associateWith { stringResource(it.title) }
    val continents = remember(locale, names) {
        CountryRegions.Continent.entries
            .map { ContinentGroup(names.getValue(it), CountryRegions.countries(it, locale)) }
            .sortedBy { it.name }
    }
    var view by rememberSaveable { mutableStateOf(CountriesView.VISITED) }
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
            item(key = "count") { WorldShare(countries.size) }
            item(key = "views") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    CountriesView.entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = view == entry,
                            onClick = { view = entry },
                            shape = SegmentedButtonDefaults.itemShape(index, CountriesView.entries.size),
                        ) {
                            Text(
                                stringResource(
                                    if (entry == CountriesView.VISITED) {
                                        R.string.travel_countries_visited
                                    } else {
                                        R.string.travel_countries_scratch_map
                                    },
                                ),
                            )
                        }
                    }
                }
            }
            when (view) {
                CountriesView.VISITED -> visited(countries, { code ->
                    CountryRegions.continentOf(code)?.let(names::get) ?: other
                }, onOpenCountry)

                CountriesView.SCRATCH_MAP -> scratchMap(countries.map { it.code }.toSet(), continents)
            }
            if (state.lookup.available && state.lookup.missing > 0) {
                item(key = "lookup") { LookUpCountries(state.lookup, onLookUp) }
            }
        }
    }
}

/** "12 countries", "6 % of the world" beside a ring that fills with the share (as iOS's gauge). */
@Composable
private fun WorldShare(count: Int) {
    val share = TravelHistory.worldShare(count)
    Row(
        Modifier.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { share.toFloat() },
                modifier = Modifier.size(RING.dp).clearAndSetSemantics {},
                color = MaterialTheme.colorScheme.tertiary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeWidth = 6.dp,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                pluralStringResource(R.plurals.travel_countries, count, count),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                stringResource(R.string.travel_world_share, (share * PERCENT).roundToLong()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The visited countries by continent, the continent with most countries first (then by name). */
private fun LazyListScope.visited(
    countries: List<TravelHistory.Country>,
    continentName: (String) -> String,
    onOpenCountry: (String) -> Unit,
) {
    val groups = countries.groupBy { continentName(it.code) }
        .toList()
        .sortedWith(
            compareByDescending<Pair<String, List<TravelHistory.Country>>> { it.second.size }.thenBy { it.first },
        )
    for ((continent, list) in groups) {
        item(key = "continent-$continent") { ContinentHeader("$continent · ${list.size}") }
        items(list, key = { it.code }) { country ->
            ListItem(
                leadingContent = {
                    Text(TravelHistory.flag(country.code) ?: WHITE_FLAG, style = MaterialTheme.typography.headlineSmall)
                },
                headlineContent = { Text(Places.countryName(country.code)) },
                supportingContent = {
                    Text(
                        pluralStringResource(
                            R.plurals.travel_country_line,
                            country.itemCount,
                            yearList(country.years),
                            country.itemCount,
                        ),
                    )
                },
                modifier = Modifier.clickable(role = Role.Button) { onOpenCountry(country.code) },
            )
        }
    }
}

/** Every country's flag by continent (as iOS's flag grid): visited in colour and a little larger, the others faint. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.scratchMap(visited: Set<String>, continents: List<ContinentGroup>) {
    val upper = visited.map { it.uppercase() }.toSet()
    for (continent in continents) {
        val seen = continent.countries.count { it in upper }
        item(key = "scratch-${continent.name}") {
            Column(Modifier.padding(bottom = 8.dp)) {
                ContinentHeader("${continent.name} · $seen/${continent.countries.size}")
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(FLAG_SPACING.dp),
                    verticalArrangement = Arrangement.spacedBy(FLAG_SPACING.dp),
                ) {
                    for (code in continent.countries) Flag(code, code in upper)
                }
            }
        }
    }
}

@Composable
private fun ContinentHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** One flag of the scratch map: a visited country in colour, scaled 1.1; the others grey at a quarter. */
@Composable
private fun Flag(code: String, visited: Boolean) {
    val name = Places.countryName(code)
    val look = if (visited) {
        Modifier.scale(VISITED_SCALE)
    } else {
        Modifier
            .alpha(UNVISITED_ALPHA)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // Grey keeps each pixel's lightness and takes its colour away.
                drawRect(Color.Gray, blendMode = BlendMode.Saturation)
            }
    }
    Box(
        Modifier
            .size(FLAG_CELL.dp)
            .clearAndSetSemantics {
                contentDescription = name
                selected = visited
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(TravelHistory.flag(code) ?: WHITE_FLAG, fontSize = FLAG_SIZE.sp, modifier = look)
    }
}

/**
 * The places without a country on the server (as iOS's last section of Countries): a button that looks them up with
 * the device's location service, and what that sends; "Looking up countries…" while it runs.
 */
@Composable
private fun LookUpCountries(lookup: CountryLookupState, onLookUp: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lookup.running) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.travel_lookup_running), style = MaterialTheme.typography.bodyMedium)
            }
        } else if (!lookup.allowed) {
            OutlinedButton(onClick = onLookUp) { Text(stringResource(R.string.travel_lookup_countries)) }
        }
        Text(
            pluralStringResource(R.plurals.travel_lookup_note, lookup.missing, lookup.missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A country's years (as iOS): "2014, 2019, 2025", or "2010–2025" for more than four. */
internal fun yearList(years: List<Int>): String = when {
    years.isEmpty() -> ""
    years.size > MAX_LISTED_YEARS -> "${years.first()}–${years.last()}"
    else -> years.joinToString(", ")
}

private const val PERCENT = 100
private const val RING = 56
private const val FLAG_CELL = 44
private const val FLAG_SIZE = 28
private const val FLAG_SPACING = 6
private const val VISITED_SCALE = 1.1f
private const val UNVISITED_ALPHA = 0.25f
private const val MAX_LISTED_YEARS = 4
private const val WHITE_FLAG = "🏳️"
