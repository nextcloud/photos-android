/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.onPlaced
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
import com.nextcloud.photos.core.domain.zoom.PinchVelocity
import com.nextcloud.photos.core.domain.zoom.SummaryBucket
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.ui.rememberReducedMotion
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
    onOpenPhoto: (Long) -> Unit = {},
    navigator: ZoomNavigator = remember { ZoomNavigator() },
    grid: ZoomGrid,
) {
    val level = state.zoom
    val haptics = LocalHapticFeedback.current
    navigator.state = state
    navigator.onColumns = onColumns
    navigator.onZoom = onZoom
    navigator.onOpenPhoto = onOpenPhoto
    navigator.tick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val pickerSpace = with(LocalDensity.current) { PICKER_SPACE.roundToPx() }
    val morph = navigator.morph
    val reducedMotion = rememberReducedMotion()
    LaunchedEffect(level) { morph.show(level, reducedMotion, navigator.controller) }
    // During a change the level that is left is still shown, fading out (SPEC §6.4, as iOS §17.5).
    val outgoing = morph.settled?.takeIf { it != level }
    // Back steps out: Days to Months, Months to Years. From Years and All Photos it leaves the screen as before.
    val backTo = backLevel(level).takeIf { state.selection.isEmpty() }
    BackHandler(enabled = backTo != null) { backTo?.let(navigator::pick) }

    Box(modifier.onPlaced { morph.space = it }) {
        grid(
            GridZoom(
                controller = navigator.controller,
                scrollTo = navigator.gridScroll,
                onPinchOut = navigator::pinchOutOfGrid,
                covered = level != LibraryZoomLevel.ALL,
                bottomPaddingPx = if (state.selection.isEmpty()) pickerSpace else 0,
            ),
        )
        ZoomGridHoles(morph, MaterialTheme.colorScheme.surface)
        listOfNotNull(outgoing, level).forEach { shown ->
            key(shown) {
                if (shown != LibraryZoomLevel.ALL) {
                    PinchableLevel(
                        level = shown,
                        summary = state.summary,
                        images = images,
                        labels = labels,
                        navigator = navigator,
                        modifier = Modifier.morphLevel(morph, incoming = shown == level, changing = outgoing != null),
                    )
                }
            }
        }
        ZoomFlights(morph, images)
        if (state.selection.isEmpty()) {
            ZoomPicker(
                level = level,
                onSelect = navigator::pick,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(start = PICKER_MARGIN, end = PICKER_MARGIN, bottom = PICKER_MARGIN),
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

    /** A day's photo: opens it in the viewer; the Days level stays underneath. */
    fun openPhoto(entry: TimelineEntry)
}

/** Moves along the ladder and remembers where the next level opens; the composition keeps its callbacks current. */
@Stable
internal class ZoomNavigator : SummaryActions {
    var state by mutableStateOf(LibraryUiState())
    var onColumns: (Int) -> Unit = {}
    var onZoom: (LibraryZoomLevel) -> Unit = {}
    var onOpenPhoto: (Long) -> Unit = {}
    var tick: () -> Unit = {}

    val ladder = LibraryZoomLadder(MIN_COLUMNS..MAX_COLUMNS, LibraryUiState.DEFAULT_COLUMNS)
    val controller = TimelineGridController()

    /** The morph between the levels (SPEC §6.4, as iOS §17.5). */
    val morph = ZoomMorph()

    /** Where the next card level opens. */
    var anchor by mutableStateOf<ZoomAnchor?>(null)
        private set

    /** Where the grid goes when it shows again. */
    var gridScroll by mutableStateOf<GridScrollRequest?>(null)
        private set

    /** The entry at the top of the cards shown, for the picker (not state: it changes on every scroll). */
    var topIndex: Int? = null

    /**
     * Shows [target], with the bucket or photo of entry [index] centred at [focusY] (at the top when null).
     *
     * @param hero the photo of the card or tile the move starts from; it travels to the card or tile it opens
     * @param fingers where a pinch started, in the zoom content
     */
    fun go(
        target: LibraryZoomStop,
        index: Int?,
        focusY: Float?,
        withHeader: Boolean = false,
        hero: TimelineEntry? = null,
        fingers: Offset? = null,
    ) {
        val now = state
        val stop = LibraryZoomStop.of(now.zoom, now.columns)
        if (target == stop) return
        tick()
        var scroll: Long? = null
        if (target is LibraryZoomStop.Grid) {
            if (target.columns != now.columns) onColumns(target.columns)
            index?.let { now.summary.entries.getOrNull(it) }?.let { entry ->
                val request = GridScrollRequest(entry.fileId, focusY?.toInt(), withHeader, (gridScroll?.id ?: 0) + 1)
                gridScroll = request
                scroll = request.id
            }
        } else {
            anchor = index?.let { ZoomAnchor(it, focusY) }
        }
        if (target.level == now.zoom) return
        val heroDestination = hero?.let { index }?.let { at ->
            if (target is LibraryZoomStop.Grid) {
                now.summary.entries.getOrNull(at)
            } else {
                now.summary.bucket(target.level, at)?.key
            }
        }
        val space = morph.space
        morph.start = MorphStart(
            from = now.zoom,
            to = target.level,
            zoomedIn = ladder.indexOf(target) > ladder.indexOf(stop),
            anchor = fingers,
            source = if (now.zoom == LibraryZoomLevel.ALL || space == null) {
                emptyMap()
            } else {
                morph.photos.frames(now.zoom, space)
            },
            heroSource = hero,
            heroDestination = heroDestination,
            gridScroll = scroll,
        )
        onZoom(target.level)
    }

    private val gridFromDays get() = ladder.target(LibraryZoomStop.Days, 1, state.columns)

    override fun openBucket(bucket: SummaryBucket) {
        val next = if (state.zoom == LibraryZoomLevel.YEARS) LibraryZoomStop.Months else LibraryZoomStop.Days
        go(next, bucket.range.first, null, hero = bucket.key)
    }

    override fun openDay(bucket: SummaryBucket) =
        go(gridFromDays, bucket.range.first, 0f, withHeader = true, hero = bucket.key)

    override fun openPhoto(entry: TimelineEntry) = onOpenPhoto(entry.fileId)

    /** All Photos at [entry], its photo travelling from the day's mosaic to its tile. */
    fun showInGrid(entry: TimelineEntry) = go(gridFromDays, state.summary.indexOf(entry.fileId), null, hero = entry)

    /** A pinch out of the densest grid: the day of the photo under the fingers. */
    fun pinchOutOfGrid(fileId: Long?, focusY: Float): Boolean {
        val index = fileId?.let { state.summary.indexOf(it) }
        go(LibraryZoomStop.Days, index, focusY, hero = index?.let { state.summary.entries.getOrNull(it) })
        return true
    }

    /**
     * A pinch on the cards of [level] ended at [scale], changing by [velocity] per second, over [bucket] at [focus];
     * its speed carries it on (as iOS `projectedScale`). Returns whether it moved to another stop.
     */
    fun pinchEnded(
        level: LibraryZoomLevel,
        scale: Float,
        velocity: Double,
        bucket: SummaryBucket?,
        focus: Offset,
    ): Boolean {
        val steps = LibraryZoomGesture.steps(LibraryZoomGesture.projectedScale(scale.toDouble(), velocity))
        if (steps == 0) return false
        val target = ladder.target(LibraryZoomStop.of(level, state.columns), steps, state.columns)
        go(target, bucket?.range?.first, focus.y, hero = bucket?.key, fingers = focus)
        return true
    }

    /** The picker: the top of the screen is kept. */
    fun pick(level: LibraryZoomLevel) = goKeepingTop(LibraryZoomStop.of(level, state.columns))

    /**
     * Ctrl +/− and Ctrl with the scroll wheel (SPEC §6.6, as iOS ⌘+/⌘−): [steps] along the ladder, positive to larger
     * photos; out of the densest grid to the days. The top of the screen is kept. Returns whether the level changed.
     */
    fun step(steps: Int): Boolean {
        val now = state
        val stop = LibraryZoomStop.of(now.zoom, now.columns)
        val target = ladder.target(stop, steps, now.columns)
        if (target == stop) return false
        goKeepingTop(target)
        return true
    }

    private fun goKeepingTop(target: LibraryZoomStop) {
        val now = state
        val index = if (now.zoom == LibraryZoomLevel.ALL) {
            controller.topPhotoId()?.let { now.summary.indexOf(it) }
        } else {
            topIndex
        }
        val focusY = if (target is LibraryZoomStop.Grid) 0f else null
        go(target, index, focusY, withHeader = true)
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
    modifier: Modifier = Modifier,
) {
    val ladder = navigator.ladder
    val morph = navigator.morph
    val buckets = summary.buckets(level)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var focus by remember { mutableStateOf(Offset.Zero) }
    val stop = LibraryZoomStop.of(level, ladder.densestGrid.columns)
    val canIn = ladder.canZoomIn(stop)
    val canOut = ladder.canZoomOut(stop)
    val currentBuckets = rememberUpdatedState(buckets)

    LaunchedEffect(Unit) {
        navigator.anchor?.let { gridState.scrollToAnchor(summary, level, it) }
        morph.readyLevel = level
    }
    DisposableEffect(level) {
        onDispose { if (morph.readyLevel == level) morph.readyLevel = null }
    }
    val photos = remember(level, morph) { LevelPhotos(level, morph) }
    LaunchedEffect(gridState, buckets) {
        snapshotFlow { gridState.firstVisibleItemIndex }.collect {
            navigator.topIndex = buckets.getOrNull(it)?.range?.first
        }
    }

    CompositionLocalProvider(LocalLevelPhotos provides photos) {
        SummaryLevel(
            level = level,
            buckets = buckets,
            images = images,
            labels = labels,
            state = gridState,
            actions = navigator,
            bottomPadding = PICKER_SPACE,
            modifier = modifier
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
                    onEnd = { value, velocity, at ->
                        val bucket = gridState.bucketAt(at, currentBuckets.value)
                        if (!navigator.pinchEnded(level, value, velocity, bucket, at)) {
                            // Not far enough: spring back.
                            scope.launch { animate(scale, 1f) { animated, _ -> scale = animated } }
                        }
                    },
                ),
        )
    }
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
 * scrolls and taps as usual. At the end it also reports the pinch's speed (scale per second) when the fingers lifted.
 * The callbacks are taken once: they must only touch state holders.
 */
private fun Modifier.pinch(
    onChange: (Float, Offset) -> Unit,
    onEnd: (scale: Float, velocity: Double, focus: Offset) -> Unit,
): Modifier = pointerInput(Unit) {
    val velocity = PinchVelocity()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var scale = 1f
        var focus = Offset.Zero
        var pinching = false
        var released: Long? = null
        velocity.reset()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.count { it.pressed }
            val time = event.changes.maxOf { it.uptimeMillis }
            if (pressed >= 2) {
                if (!pinching) {
                    pinching = true
                    focus = event.calculateCentroid(useCurrent = true)
                }
                scale *= event.calculateZoom()
                velocity.add(time, scale.toDouble())
                onChange(scale, focus)
            } else if (pinching && released == null) {
                released = time
            }
            if (pressed == 0) break
            // Once two fingers are down the gesture is a pinch until they are all up.
            if (pinching) event.changes.forEach { it.consume() }
        }
        if (pinching) onEnd(scale, velocity.velocity(released ?: 0L), focus)
    }
}

private val PICKER_SPACE = 80.dp
private val PICKER_MARGIN = 16.dp

/** The level back goes to from [level], or null when back leaves the Library (SPEC §6.4). */
internal fun backLevel(level: LibraryZoomLevel): LibraryZoomLevel? = when (level) {
    LibraryZoomLevel.DAYS -> LibraryZoomLevel.MONTHS
    LibraryZoomLevel.MONTHS -> LibraryZoomLevel.YEARS
    LibraryZoomLevel.YEARS, LibraryZoomLevel.ALL -> null
}
