/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.feature.library.R

/** The grid's test tag (Compose) and view id name (RecyclerView), for the benchmarks. */
const val TIMELINE_GRID_TAG = "timeline_grid"

/**
 * The timeline as a Compose `LazyVerticalGrid`, for the comparison with [TimelineGrid] only: the same items, tiles,
 * day/month headers (full-span items) and pinch between 3 and 9 columns with the photo under the fingers kept in
 * place. Without selection, keyboard, mouse, scrubber and the viewer transition.
 */
@Composable
internal fun LazyTimelineGrid(
    items: List<GridItem>,
    columns: Int,
    tiles: LazyGridTiles,
    onColumnsChange: (Int) -> Unit,
    onPhotoClick: (GridItem.Photo) -> Unit,
    describe: (GridItem.Photo) -> String,
    modifier: Modifier = Modifier,
    zoom: GridZoom = GridZoom(),
) {
    val labels = rememberHeaderLabels()
    val grouping = groupingFor(columns)
    val state = rememberLazyGridState()
    val anchor = remember { PinchAnchor() }
    val view = LocalView.current
    val currentItems by rememberUpdatedState(items)
    val currentColumns by rememberUpdatedState(columns)
    val currentOnColumns by rememberUpdatedState(onColumnsChange)
    val currentOnPinchOut by rememberUpdatedState(zoom.onPinchOut)
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    val bottomPadding = with(LocalDensity.current) { zoom.bottomPaddingPx.toDp() }
    LaunchedEffect(items, columns) { anchor.restore(state, items) }
    BoxWithConstraints(modifier) {
        val tileSizePx = constraints.maxWidth / columns
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            contentPadding = PaddingValues(bottom = bottomPadding),
            modifier = Modifier
                .fillMaxSize()
                .testTag(TIMELINE_GRID_TAG)
                .pointerInput(Unit) {
                    detectColumnPinch(
                        onBegin = { focus -> anchor.begin(state, currentItems, focus) },
                        onStep = { step, focus ->
                            if (step == PinchStep.OUT_OF_GRID) {
                                currentOnPinchOut?.invoke(anchor.photoId, focus.y) ?: false
                            } else {
                                val next = (currentColumns + step.delta).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
                                if (next != currentColumns) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    anchor.columnsChanged(
                                        currentItems,
                                        groupingFor(next) != groupingFor(currentColumns),
                                    )
                                    currentOnColumns(next)
                                }
                                false
                            }
                        },
                        columns = { currentColumns },
                    )
                },
        ) {
            items(
                count = items.size,
                key = { items[it].stableId },
                span = { if (items[it] is GridItem.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { if (items[it] is GridItem.Header) HEADER else TILE },
            ) { index ->
                when (val item = items[index]) {
                    is GridItem.Header -> LazyHeader(labels.label(item.section, grouping))
                    is GridItem.Photo -> LazyTile(item, tileSizePx, tiles, placeholder, describe, onPhotoClick)
                }
            }
        }
    }
}

@Composable
private fun LazyHeader(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = HEADER_SP.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = HEADER_PADDING_DP.dp,
                top = HEADER_TOP_PADDING_DP.dp,
                end = HEADER_PADDING_DP.dp,
                bottom = HEADER_BOTTOM_PADDING_DP.dp,
            )
            .semantics { heading() },
    )
}

@Composable
private fun LazyTile(
    photo: GridItem.Photo,
    sizePx: Int,
    tiles: LazyGridTiles,
    placeholder: Color,
    describe: (GridItem.Photo) -> String,
    onClick: (GridItem.Photo) -> Unit,
) {
    val entry = photo.entry
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(TILE_GAP_DP.dp)
            .background(placeholder)
            .semantics { contentDescription = describe(photo) }
            .clickable { onClick(photo) },
    ) {
        tiles.Tile(entry, sizePx, Modifier.fillMaxSize())
        if (entry.favorite) {
            Icon(
                painterResource(R.drawable.ic_tile_favorite),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(BADGE_MARGIN_DP.dp).size(BADGE_DP.dp),
            )
        }
    }
}

/**
 * Two fingers are a pinch, never a scroll: seen before the grid scrolls (initial pass) and consumed. [onStep] gets
 * each step of 1.25×; it returns true when the pinch was handed to another zoom level, which then has the rest of it.
 */
private suspend fun PointerInputScope.detectColumnPinch(
    onBegin: (Offset) -> Unit,
    onStep: (PinchStep, Offset) -> Boolean,
    columns: () -> Int,
) {
    val minSpan = MIN_PINCH_SPAN_DP.dp.toPx()
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var accumulated = 1f
        var pinching = false
        var handedOver = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val focus = event.calculateCentroid()
                if (!pinching) {
                    pinching = true
                    onBegin(focus)
                }
                if (!handedOver && event.calculateCentroidSize() * 2 >= minSpan) {
                    accumulated *= event.calculateZoom()
                    PinchStep.of(accumulated, columns())?.let { step ->
                        accumulated = 1f
                        handedOver = onStep(step, focus)
                    }
                }
            }
            if (pinching) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

/** One step of a pinch: a column more or fewer, or out of the densest grid to the days. */
private enum class PinchStep(val delta: Int) {
    FEWER(-1),
    MORE(1),
    OUT_OF_GRID(0),
    ;

    companion object {
        fun of(accumulated: Float, columns: Int): PinchStep? = when {
            accumulated < 1 / ZOOM_STEP && columns >= MAX_COLUMNS -> OUT_OF_GRID
            accumulated > ZOOM_STEP -> FEWER
            accumulated < 1 / ZOOM_STEP -> MORE
            else -> null
        }
    }
}

/** Keeps the photo under the fingers in place when the column count (and maybe the sections) change. */
private class PinchAnchor {
    var photoId: Long? = null
        private set
    private var focusY = 0f
    private var sizeAtBegin = 0

    /** The list shown when the columns changed; the anchor holds until the list for the new count arrived. */
    private var itemsAtChange: List<GridItem>? = null

    fun begin(state: LazyGridState, items: List<GridItem>, focus: Offset) {
        val visible = state.layoutInfo.visibleItemsInfo
        val under = visible.firstOrNull { info ->
            focus.x >= info.offset.x && focus.x < info.offset.x + info.size.width &&
                focus.y >= info.offset.y && focus.y < info.offset.y + info.size.height
        } ?: visible.firstOrNull()
        val index = under?.index ?: return
        photoId = (items.getOrNull(index) as? GridItem.Photo ?: items.getOrNull(index + 1) as? GridItem.Photo)
            ?.entry?.fileId
        focusY = focus.y
        sizeAtBegin = under.size.height
        itemsAtChange = null
    }

    /** With [regrouped] (days ↔ months) a new list follows; otherwise the same list shows in the new columns. */
    private var regrouped = false

    fun columnsChanged(items: List<GridItem>, regrouped: Boolean) {
        itemsAtChange = items
        this.regrouped = regrouped
    }

    suspend fun restore(state: LazyGridState, items: List<GridItem>) {
        val pending = itemsAtChange ?: return
        val id = photoId ?: return
        val index = items.indexOfFirst { it is GridItem.Photo && it.entry.fileId == id }
        if (index >= 0) {
            state.scrollToItem(index)
            state.scrollBy(-(focusY - sizeAtBegin / 2f).coerceAtLeast(0f))
        }
        if (!regrouped || items !== pending) itemsAtChange = null
    }
}

private const val HEADER = 0
private const val TILE = 1
private const val HEADER_SP = 16
private const val HEADER_PADDING_DP = 16
private const val HEADER_TOP_PADDING_DP = 20
private const val HEADER_BOTTOM_PADDING_DP = 8
private const val TILE_GAP_DP = 0.5f
private const val BADGE_DP = 16
private const val BADGE_MARGIN_DP = 4
private const val ZOOM_STEP = 1.25f
private const val MIN_PINCH_SPAN_DP = 16
