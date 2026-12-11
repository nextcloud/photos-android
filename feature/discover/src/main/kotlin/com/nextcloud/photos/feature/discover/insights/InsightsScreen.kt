/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.insights.InsightsState
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.insights.InsightsBar
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.domain.insights.InsightsSummary
import com.nextcloud.photos.core.domain.insights.KeeperRate
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.cleanup.BackButton
import java.text.NumberFormat
import java.util.Locale

/**
 * Insights (SPEC §7.8, as iOS `InsightsScreen`, iOS SPEC §16.5.1): cameras and lenses (ranked, six then "Show all"),
 * focal lengths, apertures, ISO and shutter speeds, time of day, and the keeper rate by lens. Every bar opens its
 * photos ([onOpen] with the filter and the bar's title).
 */
@Composable
fun InsightsRoute(
    onOpen: (filter: InsightsFilter, title: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: InsightsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    InsightsScreen(state, onOpen, onBack, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    state: InsightsState?,
    onOpen: (filter: InsightsFilter, title: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.insights_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        val summary = state?.summary
        when {
            state == null -> Box(Modifier.fillMaxSize().padding(padding)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            summary == null || (summary.isEmpty && state.unread == 0) -> Box(Modifier.fillMaxSize().padding(padding)) {
                StateMessage(
                    icon = Icons.Outlined.CameraAlt,
                    title = stringResource(R.string.insights_empty_title),
                    message = stringResource(R.string.insights_empty_message),
                )
            }

            else -> Cards(state, summary, onOpen, Modifier.fillMaxSize().padding(padding))
        }
    }
}

@Composable
private fun Cards(
    state: InsightsState,
    summary: InsightsSummary,
    onOpen: (InsightsFilter, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") { Header(state, summary) }
        if (summary.cameras.isNotEmpty()) {
            item(key = "cameras") {
                Ranked(R.string.insights_cameras, summary.cameras) { onOpen(InsightsFilter.Camera(it), it) }
            }
        }
        if (summary.lenses.isNotEmpty()) {
            item(key = "lenses") {
                Ranked(R.string.insights_lenses, summary.lenses) { onOpen(InsightsFilter.Lens(it), it) }
            }
        }
        chart("focal", R.string.insights_focal_lengths, summary.focalLengths, onOpen, R.string.insights_focal_note) {
            InsightsLabels.focalLength(it, locale) to InsightsFilter.FocalLength(it)
        }
        chart("aperture", R.string.insights_apertures, summary.apertures, onOpen) {
            InsightsLabels.aperture(it, locale) to InsightsFilter.Aperture(it)
        }
        chart("iso", R.string.insights_iso, summary.isos, onOpen) {
            InsightsLabels.iso(it, locale) to InsightsFilter.Iso(it)
        }
        chart("shutter", R.string.insights_shutter_speeds, summary.shutterSpeeds, onOpen) {
            InsightsLabels.shutter(it, locale) to InsightsFilter.Shutter(it)
        }
        item(key = "hours") {
            val bars = summary.hours.mapIndexed { hour, count -> InsightsBar(hour, count) }
            BarChart(R.string.insights_time_of_day, bars, onOpen, compact = true) { hour ->
                InsightsLabels.hour(hour, locale) to InsightsFilter.Hour(hour)
            }
        }
        item(key = "keepers") { Keepers(summary, onOpen) }
    }
}

/** A bar chart card for a scale; nothing when no photo has that value. */
@Suppress("LongParameterList") // the card's key, title, bars and note, and what a bar opens
private fun LazyListScope.chart(
    key: String,
    title: Int,
    bars: List<InsightsBar<Double>>,
    onOpen: (InsightsFilter, String) -> Unit,
    note: Int? = null,
    label: (Double) -> Pair<String, InsightsFilter>,
) {
    if (bars.isEmpty()) return
    item(key = key) { BarChart(title, bars, onOpen, note = note, label = label) }
}

/** "1,234 photos analysed · 56 reviewed", and while camera data is read "Reading camera data: 120 of 5,000 photos". */
@Composable
private fun Header(state: InsightsState, summary: InsightsSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            pluralStringResource(R.plurals.insights_analysed, summary.withCameraData, count(summary.withCameraData)),
            style = MaterialTheme.typography.titleMedium,
        )
        if (summary.reviewed > 0) {
            Text(
                pluralStringResource(R.plurals.insights_reviewed, summary.keepers, count(summary.keepers)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.unread > 0) {
            val read = state.total - state.unread
            Text(
                pluralStringResource(R.plurals.insights_reading, state.total, count(read), count(state.total)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = { if (state.total == 0) 0f else read.toFloat() / state.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun InsightsCard(title: Int, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

/** Cameras or lenses, most used first: six, then "Show all" (as iOS). */
@Composable
private fun Ranked(title: Int, bars: List<InsightsBar<String>>, onOpen: (String) -> Unit) {
    var all by rememberSaveable(title) { mutableStateOf(false) }
    val top = bars.maxOf { it.count }.coerceAtLeast(1)
    InsightsCard(title) {
        (if (all) bars else bars.take(RANKED)).forEach { bar ->
            val description = pluralStringResource(R.plurals.insights_bar, bar.count, bar.key, count(bar.count))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpen(bar.key) }
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                    }
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bar.key,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        count(bar.count),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth(bar.count.toFloat() / top)
                        .height(BAR_THICKNESS)
                        .clip(RoundedCornerShape(BAR_THICKNESS / 2))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        if (bars.size > RANKED) {
            TextButton(onClick = { all = !all }) {
                Text(stringResource(if (all) R.string.insights_show_less else R.string.insights_show_all))
            }
        }
    }
}

/** Vertical bars in the scale's order, each with its label below; scrolls sideways when there are many. */
@Composable
private fun <K> BarChart(
    title: Int,
    bars: List<InsightsBar<K>>,
    onOpen: (InsightsFilter, String) -> Unit,
    compact: Boolean = false,
    note: Int? = null,
    label: (K) -> Pair<String, InsightsFilter>,
) {
    val top = bars.maxOf { it.count }.coerceAtLeast(1)
    InsightsCard(title) {
        val openLabel = stringResource(R.string.insights_open_photos)
        val density = LocalDensity.current
        Row(
            Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT)
                .horizontalScroll(rememberScrollState())
                .then(if (compact) Modifier.compactTaps(bars, density, label, onOpen) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(if (compact) HOUR_GAP else 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEach { bar ->
                val (text, filter) = label(bar.key)
                val description = pluralStringResource(R.plurals.insights_bar, bar.count, text, count(bar.count))
                Column(
                    Modifier
                        .width(if (compact) HOUR_WIDTH else BAR_WIDTH)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .then(
                            if (compact) {
                                // 24 hours are too narrow to tap one by one (SPEC §6.5: 48 dp): the chart takes the
                                // taps, TalkBack opens an hour through its action.
                                Modifier.clearAndSetSemantics {
                                    contentDescription = description
                                    if (bar.count > 0) {
                                        customActions = listOf(
                                            CustomAccessibilityAction(openLabel) {
                                                onOpen(filter, text)
                                                true
                                            },
                                        )
                                    }
                                }
                            } else {
                                Modifier
                                    .clickable(enabled = bar.count > 0) { onOpen(filter, text) }
                                    .clearAndSetSemantics {
                                        contentDescription = description
                                        role = Role.Button
                                    }
                            },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    val share = maxOf(bar.count.toFloat() / top, MIN_BAR)
                    // The empty part above the bar: the bar takes only its share of the height.
                    if (share < 1f) Spacer(Modifier.weight(1f - share))
                    if (!compact) {
                        Text(
                            count(bar.count),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(share)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                if (bar.count > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            ),
                    )
                    if (!compact || (bar.key as? Int)?.rem(HOUR_LABEL_EVERY) == 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (compact) (bar.key as Int).toString() else text,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.wrapContentWidth(unbounded = true),
                        )
                    } else {
                        Spacer(Modifier.height(LABEL_SPACE))
                    }
                }
            }
        }
        note?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Taps on a compact chart open the bar under the finger, the nearest one in the gaps. */
private fun <K> Modifier.compactTaps(
    bars: List<InsightsBar<K>>,
    density: Density,
    label: (K) -> Pair<String, InsightsFilter>,
    onOpen: (InsightsFilter, String) -> Unit,
): Modifier = pointerInput(bars) {
    val step = with(density) { (HOUR_WIDTH + HOUR_GAP).toPx() }
    detectTapGestures { position ->
        val bar = bars.getOrNull((position.x / step).toInt()) ?: return@detectTapGestures
        if (bar.count > 0) {
            val (text, filter) = label(bar.key)
            onOpen(filter, text)
        }
    }
}

/**
 * Keeper rate by lens (photos without a lens name by camera), best first; before anything was rated it explains how
 * to rate (as iOS).
 */
@Composable
private fun Keepers(summary: InsightsSummary, onOpen: (InsightsFilter, String) -> Unit) {
    InsightsCard(R.string.insights_keepers) {
        if (summary.keeperRates.isEmpty()) {
            Text(
                stringResource(
                    if (summary.reviewed == 0) R.string.insights_keepers_none else R.string.insights_keepers_few,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        summary.keeperRates.forEach { rate -> KeeperRow(rate, onOpen) }
    }
}

@Composable
private fun KeeperRow(rate: KeeperRate, onOpen: (InsightsFilter, String) -> Unit) {
    val name = rate.lens ?: rate.camera.orEmpty()
    val percent = NumberFormat.getPercentInstance().format(rate.rate)
    val line = stringResource(R.string.insights_keeper_line, count(rate.keepers), count(rate.total))
    val title = stringResource(R.string.insights_keepers_of, name)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = rate.keepers > 0) { onOpen(rate.filter, title) }
            .clearAndSetSemantics {
                contentDescription = "$name, $percent, $line"
                role = Role.Button
            }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(percent, style = MaterialTheme.typography.labelLarge)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(BAR_THICKNESS)
                .clip(RoundedCornerShape(BAR_THICKNESS / 2))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(rate.rate.toFloat())
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.tertiary),
            )
        }
        Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun count(value: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

private const val RANKED = 6
private const val MIN_BAR = 0.02f
private const val HOUR_LABEL_EVERY = 6
private val BAR_THICKNESS = 8.dp
private val CHART_HEIGHT = 160.dp
private val BAR_WIDTH = 60.dp
private val HOUR_WIDTH = 10.dp
private val HOUR_GAP = 2.dp
private val LABEL_SPACE = 20.dp
