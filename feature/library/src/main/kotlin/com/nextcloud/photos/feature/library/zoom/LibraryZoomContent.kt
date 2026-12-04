/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.zoom.LibrarySummary
import com.nextcloud.photos.core.domain.zoom.LibraryZoomGesture
import com.nextcloud.photos.core.domain.zoom.LibraryZoomLadder
import com.nextcloud.photos.core.domain.zoom.LibraryZoomStop
import com.nextcloud.photos.core.domain.zoom.SummaryBucket
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.library.LibraryUiState
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.feature.library.grid.GridScrollRequest
import com.nextcloud.photos.feature.library.grid.GridZoom
import com.nextcloud.photos.feature.library.grid.HeaderLabels
import com.nextcloud.photos.feature.library.grid.MAX_COLUMNS
import com.nextcloud.photos.feature.library.grid.MIN_COLUMNS
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGridController
import kotlinx.coroutines.launch

/** Where a level opens: the bucket holding entry [index] of the summary, centred at [focusY] (the top when null). */
internal data class ZoomAnchor(val index: Int, val focusY: Float?)

/** What the grid below the levels needs; the zoom content passes it to [grid]. */
internal typealias ZoomGrid = @Composable (GridZoom) -> Unit

/**
 * The Library's zoom levels (SPEC §6.4, as iOS §15.5): the grid (All Photos) with Years, Months and Days drawn
 * over it as cards; a pinch moves along [LibraryZoomLadder], a floating picker jumps between the levels, and taps
 * open the next one.
 *
 * @param grid the photo grid, which stays underneath the cards with its scroll position
 */
@Composable
internal fun LibraryZoomContent(
    state: LibraryUiState,
    images: TileImageLoader,
    labels: HeaderLabels,
    onColumns: (Int) -> Unit,
    onZoom: (LibraryZoomLevel) -> Unit,
    modifier: Modifier = Modifier,
    grid: ZoomGrid,
) {
    val level = state.zoom
    val haptics = LocalHapticFeedback.current
    val navigator = remember { ZoomNavigator() }
    navigator.state = state
    navigator.onColumns = onColumns
    navigator.onZoom = onZoom
    navigator.tick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val pickerSpace = with(LocalDensity.current) { PICKER_SPACE.roundToPx() }

    Box(modifier) {
        grid(
            GridZoom(
                controller = navigator.controller,
                scrollTo = navigator.gridScroll,
                onPinchOut = navigator::pinchOutOfGrid,
                covered = level != LibraryZoomLevel.ALL,
                bottomPaddingPx = if (state.selection.isEmpty()) pickerSpace else 0,
            ),
        )
        Crossfade(targetState = level, animationSpec = tween(CROSSFADE_MS), label = "zoom") { shown ->
            if (shown != LibraryZoomLevel.ALL) {
                PinchableLevel(
                    level = shown,
                    summary = state.summary,
                    images = images,
                    labels = labels,
                    navigator = navigator,
                )
            }
        }
        if (state.selection.isEmpty()) {
            ZoomPicker(
                level = level,
                onSelect = navigator::pick,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = PICKER_MARGIN),
            )
        }
    }
}

/** What the cards of a level do when tapped (SPEC §6.4, as iOS §15.5 Taps). */
internal interface SummaryActions {
    /** A year or month card: open the next level at it. */
    fun openBucket(bucket: SummaryBucket)

    /** A day's date: All Photos at the day. */
    fun openDay(bucket: SummaryBucket)

    /** A day's photo: All Photos at the photo. */
    fun openPhoto(entry: TimelineEntry)
}

/** Moves along the ladder and remembers where the next level opens; the composition keeps its callbacks current. */
@Stable
internal class ZoomNavigator : SummaryActions {
    var state by mutableStateOf(LibraryUiState())
    var onColumns: (Int) -> Unit = {}
    var onZoom: (LibraryZoomLevel) -> Unit = {}
    var tick: () -> Unit = {}

    val ladder = LibraryZoomLadder(MIN_COLUMNS..MAX_COLUMNS, LibraryUiState.DEFAULT_COLUMNS)
    val controller = TimelineGridController()

    /** Where the next card level opens. */
    var anchor by mutableStateOf<ZoomAnchor?>(null)
        private set

    /** Where the grid goes when it shows again. */
    var gridScroll by mutableStateOf<GridScrollRequest?>(null)
        private set

    /** The entry at the top of the cards shown, for the picker (not state: it changes on every scroll). */
    var topIndex: Int? = null

    /** Shows [target], with the bucket or photo of entry [index] centred at [focusY] (at the top when null). */
    fun go(target: LibraryZoomStop, index: Int?, focusY: Float?, withHeader: Boolean = false) {
        val now = state
        if (target == LibraryZoomStop.of(now.zoom, now.columns)) return
        tick()
        if (target is LibraryZoomStop.Grid) {
            if (target.columns != now.columns) onColumns(target.columns)
            index?.let { now.summary.entries.getOrNull(it) }?.let { entry ->
                gridScroll = GridScrollRequest(entry.fileId, focusY?.toInt(), withHeader, (gridScroll?.id ?: 0) + 1)
            }
        } else {
            anchor = index?.let { ZoomAnchor(it, focusY) }
        }
        if (target.level != now.zoom) onZoom(target.level)
    }

    private val gridFromDays get() = ladder.target(LibraryZoomStop.Days, 1, state.columns)

    override fun openBucket(bucket: SummaryBucket) {
        val next = if (state.zoom == LibraryZoomLevel.YEARS) LibraryZoomStop.Months else LibraryZoomStop.Days
        go(next, bucket.range.first, null)
    }

    override fun openDay(bucket: SummaryBucket) = go(gridFromDays, bucket.range.first, 0f, withHeader = true)

    override fun openPhoto(entry: TimelineEntry) = go(gridFromDays, state.summary.indexOf(entry.fileId), null)

    /** A pinch out of the densest grid: the day of the photo under the fingers. */
    fun pinchOutOfGrid(fileId: Long?, focusY: Float): Boolean {
        go(LibraryZoomStop.Days, fileId?.let { state.summary.indexOf(it) }, focusY)
        return true
    }

    /** A pinch on the cards of [level] ended; returns whether it moved to another stop. */
    fun pinchEnded(level: LibraryZoomLevel, scale: Float, index: Int?, focusY: Float): Boolean {
        val steps = LibraryZoomGesture.steps(scale.toDouble())
        if (steps == 0) return false
        go(ladder.target(LibraryZoomStop.of(level, state.columns), steps, state.columns), index, focusY)
        return true
    }

    /** The picker: the top of the screen is kept. */
    fun pick(level: LibraryZoomLevel) {
        val now = state
        val index = if (now.zoom == LibraryZoomLevel.ALL) {
            controller.topPhotoId()?.let { now.summary.indexOf(it) }
        } else {
            topIndex
        }
        val focusY = if (level == LibraryZoomLevel.ALL) 0f else null
        go(LibraryZoomStop.of(level, now.columns), index, focusY, withHeader = true)
    }
}

/** A level of cards that follows the fingers of a pinch, scaled around them, and opens at [anchor]. */
@Composable
private fun PinchableLevel(
    level: LibraryZoomLevel,
    summary: LibrarySummary,
    images: TileImageLoader,
    labels: HeaderLabels,
    navigator: ZoomNavigator,
) {
    val ladder = navigator.ladder
    val buckets = summary.buckets(level)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var focus by remember { mutableStateOf(Offset.Zero) }
    val stop = LibraryZoomStop.of(level, ladder.densestGrid.columns)
    val canIn = ladder.canZoomIn(stop)
    val canOut = ladder.canZoomOut(stop)
    val currentBuckets = rememberUpdatedState(buckets)

    LaunchedEffect(Unit) { navigator.anchor?.let { gridState.scrollToAnchor(summary, level, it) } }
    LaunchedEffect(gridState, buckets) {
        snapshotFlow { gridState.firstVisibleItemIndex }.collect {
            navigator.topIndex = buckets.getOrNull(it)?.range?.first
        }
    }

    SummaryLevel(
        level = level,
        buckets = buckets,
        images = images,
        labels = labels,
        state = gridState,
        actions = navigator,
        bottomPadding = PICKER_SPACE,
        modifier = Modifier
            .graphicsLayer {
                val shown = LibraryZoomGesture.displayScale(scale.toDouble(), canIn, canOut).toFloat()
                scaleX = shown
                scaleY = shown
                if (size.width > 0 && size.height > 0) {
                    transformOrigin = TransformOrigin(focus.x / size.width, focus.y / size.height)
                }
            }
            .pinch(
                onChange = { value, at ->
                    scale = value
                    focus = at
                },
                onEnd = { value, at ->
                    val bucket = gridState.bucketAt(at, currentBuckets.value)
                    if (!navigator.pinchEnded(level, value, bucket?.range?.first, at.y)) {
                        // Not far enough: spring back.
                        scope.launch { animate(scale, 1f) { animated, _ -> scale = animated } }
                    }
                },
            ),
    )
}

/** Scrolls so that the bucket holding the anchor's entry is centred at its height, or at the top. */
private suspend fun LazyGridState.scrollToAnchor(summary: LibrarySummary, level: LibraryZoomLevel, anchor: ZoomAnchor) {
    val index = summary.bucketIndex(level, anchor.index) ?: return
    scrollToItem(index)
    val focusY = anchor.focusY ?: return
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    scrollBy(item.offset.y + item.size.height / 2f - focusY)
}

/** The bucket of the card under [point], in the grid's coordinates. */
private fun LazyGridState.bucketAt(point: Offset, buckets: List<SummaryBucket>): SummaryBucket? {
    val items = layoutInfo.visibleItemsInfo
    val hit = items.firstOrNull {
        point.x >= it.offset.x && point.x < it.offset.x + it.size.width &&
            point.y >= it.offset.y && point.y < it.offset.y + it.size.height
    } ?: items.minByOrNull { kotlin.math.abs(it.offset.y + it.size.height / 2f - point.y) }
    return hit?.let { buckets.getOrNull(it.index) }
}

/**
 * Two fingers: reports the pinch's scale and where it started, and keeps the list from scrolling meanwhile. One finger
 * scrolls and taps as usual. The callbacks are taken once: they must only touch state holders.
 */
private fun Modifier.pinch(onChange: (Float, Offset) -> Unit, onEnd: (Float, Offset) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var scale = 1f
            var focus = Offset.Zero
            var pinching = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.count { it.pressed }
                if (pressed == 0) break
                if (pressed >= 2) {
                    if (!pinching) {
                        pinching = true
                        focus = event.calculateCentroid(useCurrent = true)
                    }
                    scale *= event.calculateZoom()
                    onChange(scale, focus)
                }
                // Once two fingers are down the gesture is a pinch until they are all up.
                if (pinching) event.changes.forEach { it.consume() }
            }
            if (pinching) onEnd(scale, focus)
        }
    }

/** The floating Years · Months · Days · All Photos picker, hidden while selecting (SPEC §6.4, iOS §15.5 Picker). */
@Composable
internal fun ZoomPicker(level: LibraryZoomLevel, onSelect: (LibraryZoomLevel) -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.library_zoom_picker)
    Surface(
        modifier = modifier.semantics { contentDescription = description },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = PICKER_ELEVATION,
        shadowElevation = PICKER_ELEVATION,
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.padding(PICKER_PADDING)) {
            val options = LibraryZoomLevel.entries
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == level,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = {},
                    label = {
                        Text(stringResource(option.label()), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    },
                )
            }
        }
    }
}

private fun LibraryZoomLevel.label() = when (this) {
    LibraryZoomLevel.YEARS -> R.string.library_zoom_years
    LibraryZoomLevel.MONTHS -> R.string.library_zoom_months
    LibraryZoomLevel.DAYS -> R.string.library_zoom_days
    LibraryZoomLevel.ALL -> R.string.library_zoom_all
}

private val PICKER_SPACE = 80.dp
private val PICKER_MARGIN = 16.dp
private val PICKER_PADDING = 4.dp
private val PICKER_ELEVATION = 3.dp
private const val CROSSFADE_MS = 250
