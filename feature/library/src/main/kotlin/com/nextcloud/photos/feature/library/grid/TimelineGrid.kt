/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.feature.library.R
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Smallest and largest column count of the phone grid (SPEC §6.4). */
const val MIN_COLUMNS = 3
const val MAX_COLUMNS = 9

/** Day headers when zoomed in, month headers when zoomed out. */
fun groupingFor(columns: Int): Grouping = if (columns <= DAY_HEADER_MAX_COLUMNS) Grouping.DAY else Grouping.MONTH

private const val DAY_HEADER_MAX_COLUMNS = 5

/**
 * The timeline grid: a RecyclerView hosted in Compose for scroll performance with 100 000 items (SPEC §2, §6.4), pinch
 * to change the column count with the photo under the fingers kept in place, and the date scrubber.
 */
@Composable
fun TimelineGrid(
    items: List<GridItem>,
    columns: Int,
    images: TileImageLoader,
    onColumnsChange: (Int) -> Unit,
    onPhotoClick: (GridItem.Photo) -> Unit,
    describe: (GridItem.Photo) -> String,
    modifier: Modifier = Modifier,
    selection: Set<Long> = emptySet(),
    onSelectionChange: (Set<Long>) -> Unit = {},
) {
    val colors = GridColors(
        placeholder = MaterialTheme.colorScheme.surfaceVariant.toArgb(),
        headerText = MaterialTheme.colorScheme.onSurface.toArgb(),
        background = MaterialTheme.colorScheme.surface.toArgb(),
        selection = MaterialTheme.colorScheme.primary.toArgb(),
    )
    val words = HeaderLabels.Words(stringResource(R.string.library_today), stringResource(R.string.library_yesterday))
    val context = LocalContext.current
    val currentOnColumns = rememberUpdatedState(onColumnsChange)
    val currentOnClick = rememberUpdatedState(onPhotoClick)
    val currentDescribe = rememberUpdatedState(describe)
    val currentOnSelection = rememberUpdatedState(onSelectionChange)
    val labels = remember(words) {
        HeaderLabels({ LocalDate.now(ZoneId.systemDefault()) }, Locale.getDefault(), words)
    }
    AndroidView(
        modifier = modifier,
        factory = {
            TimelineGridLayout(
                context = context,
                colors = colors,
                images = images,
                labels = labels,
                describe = { currentDescribe.value(it) },
                onOpen = { currentOnClick.value(it) },
                onColumnsChange = { currentOnColumns.value(it) },
                onSelectionChange = { currentOnSelection.value(it) },
            )
        },
        update = { layout ->
            layout.show(items, columns)
            layout.select(selection)
        },
    )
}

/** RecyclerView plus scrubber; keeps the anchor photo in place when the column count changes. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class TimelineGridLayout(
    context: Context,
    colors: GridColors,
    images: TileImageLoader,
    private val labels: HeaderLabels,
    describe: (GridItem.Photo) -> String,
    private val onOpen: (GridItem.Photo) -> Unit,
    private val onColumnsChange: (Int) -> Unit,
    private val onSelectionChange: (Set<Long>) -> Unit,
) : FrameLayout(context) {

    private val adapter = TimelineAdapter(
        images = images,
        labels = labels,
        colors = colors,
        describe = describe,
        onPhotoClick = { photo, _ -> onTileClick(photo) },
        onPhotoLongClick = { photo, position -> startDragSelection(photo, position) },
        onHeaderClick = { header -> toggleSection(header) },
    )

    // Drag-to-select (SPEC §6.4): the range from the long-pressed tile to the tile under the finger.
    private var dragStart = RecyclerView.NO_POSITION
    private var dragBase: Set<Long> = emptySet()

    private val layoutManager = GridLayoutManager(context, MIN_COLUMNS + 1)
    private val recycler = RecyclerView(context)
    private val scrubber = DateScrubber(context, colors)
    private var columns = 0
    private var pinchAnchor: Int = RecyclerView.NO_POSITION

    init {
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) =
                if (adapter.getItemViewType(position) == TimelineAdapter.HEADER) layoutManager.spanCount else 1
        }
        recycler.layoutManager = layoutManager
        recycler.adapter = adapter
        recycler.setHasFixedSize(true)
        recycler.itemAnimator = null
        recycler.setItemViewCacheSize(ITEM_CACHE)
        recycler.setBackgroundColor(colors.background)
        // A thin gap between tiles, as in the iOS grid.
        val gap = (resources.displayMetrics.density * TILE_GAP_DP).toInt()
        recycler.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(
                outRect: android.graphics.Rect,
                view: android.view.View,
                parent: RecyclerView,
                state: RecyclerView.State,
            ) {
                if (parent.getChildViewHolder(view) is TimelineAdapter.TileHolder) outRect.set(gap, gap, gap, gap)
            }
        })
        addView(recycler, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrubber, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val count = adapter.itemCount
                if (count == 0) return
                scrubber.position = layoutManager.findFirstVisibleItemPosition().toFloat() / count
                if (dy != 0) scrubber.reveal()
            }
        })
        scrubber.onScrub = { fraction ->
            val count = adapter.itemCount
            if (count > 0) layoutManager.scrollToPositionWithOffset((fraction * (count - 1)).toInt(), 0)
        }
        scrubber.bubbleText = { fraction -> monthAt(fraction) }

        val detector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                private var accumulated = 1f

                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    accumulated = 1f
                    val child = recycler.findChildViewUnder(detector.focusX, detector.focusY)
                    pinchAnchor = child?.let { recycler.getChildAdapterPosition(it) }
                        ?: layoutManager.findFirstVisibleItemPosition()
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    accumulated *= detector.scaleFactor
                    val next = when {
                        accumulated > ZOOM_STEP -> columns - 1
                        accumulated < 1 / ZOOM_STEP -> columns + 1
                        else -> return true
                    }.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
                    accumulated = 1f
                    if (next != columns) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        onColumnsChange(next)
                    }
                    return true
                }
            },
        )
        recycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                detector.onTouchEvent(e)
                if (dragStart != RecyclerView.NO_POSITION) {
                    dragTo(e)
                    return true
                }
                return detector.isInProgress
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                detector.onTouchEvent(e)
                if (dragStart != RecyclerView.NO_POSITION) dragTo(e)
            }
        })
    }

    fun select(selection: Set<Long>) = adapter.updateSelection(selection.isNotEmpty(), selection)

    private fun onTileClick(photo: GridItem.Photo) {
        if (!adapter.selectionMode) {
            onOpen(photo)
            return
        }
        val id = photo.entry.fileId
        onSelectionChange(if (id in adapter.selection) adapter.selection - id else adapter.selection + id)
    }

    private fun startDragSelection(photo: GridItem.Photo, position: Int) {
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        dragBase = adapter.selection
        dragStart = position
        onSelectionChange(adapter.selection + photo.entry.fileId)
    }

    private fun dragTo(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragStart = RecyclerView.NO_POSITION
                return
            }

            MotionEvent.ACTION_MOVE -> Unit

            else -> return
        }
        // Scroll along when the finger is near the top or bottom edge.
        val edge = height * AUTOSCROLL_EDGE
        when {
            event.y < edge -> recycler.scrollBy(0, -AUTOSCROLL_PX)
            event.y > height - edge -> recycler.scrollBy(0, AUTOSCROLL_PX)
        }
        val child = recycler.findChildViewUnder(event.x, event.y) ?: return
        val position = recycler.getChildAdapterPosition(child).takeIf { it != RecyclerView.NO_POSITION } ?: return
        val range = adapter.currentList.subList(minOf(dragStart, position), maxOf(dragStart, position) + 1)
        val ids = range.filterIsInstance<GridItem.Photo>().map { it.entry.fileId }
        val next = dragBase + ids
        if (next != adapter.selection) {
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            onSelectionChange(next)
        }
    }

    /** In selection mode a header selects its whole day or month, or deselects it when all are selected. */
    private fun toggleSection(header: GridItem.Header) {
        if (!adapter.selectionMode) return
        val ids = header.section.items.map { it.fileId }.toSet()
        onSelectionChange(if (adapter.selection.containsAll(ids)) adapter.selection - ids else adapter.selection + ids)
    }

    fun show(items: List<GridItem>, newColumns: Int) {
        val grouping = groupingFor(newColumns)
        val columnsChanged = newColumns != columns
        val anchorId = if (columnsChanged && columns != 0) anchorStableId() else null
        if (columnsChanged) {
            columns = newColumns
            layoutManager.spanCount = newColumns
            adapter.grouping = grouping
            adapter.tileSizePx =
                if (width > 0) width / newColumns else resources.displayMetrics.widthPixels / newColumns
        }
        adapter.submitList(items) {
            scrubber.years = yearFractions(items)
            anchorId?.let { id ->
                val position = items.indexOfFirst { it.stableId == id }
                if (position >= 0) layoutManager.scrollToPositionWithOffset(position, height / ANCHOR_HEIGHT_DIVISOR)
            }
        }
    }

    private fun anchorStableId(): Long? {
        val position =
            pinchAnchor.takeIf { it != RecyclerView.NO_POSITION } ?: layoutManager.findFirstVisibleItemPosition()
        pinchAnchor = RecyclerView.NO_POSITION
        val item = adapter.currentList.getOrNull(position) ?: return null
        // Section headers change between day and month grouping; anchor on a photo.
        return (item as? GridItem.Photo)?.stableId
            ?: (adapter.currentList.getOrNull(position + 1) as? GridItem.Photo)?.stableId
    }

    private fun yearFractions(items: List<GridItem>): List<Pair<Float, String>> {
        if (items.isEmpty()) return emptyList()
        val result = mutableListOf<Pair<Float, String>>()
        var lastYear = -1
        items.forEachIndexed { index, item ->
            if (item is GridItem.Header && item.section.year != lastYear) {
                lastYear = item.section.year
                result += index.toFloat() / items.size to lastYear.toString()
            }
        }
        return result
    }

    private fun monthAt(fraction: Float): String {
        val list = adapter.currentList
        if (list.isEmpty()) return ""
        val item = list[(fraction * (list.size - 1)).toInt().coerceIn(0, list.lastIndex)]
        val section = when (item) {
            is GridItem.Header -> item.section
            is GridItem.Photo -> item.section
        }
        return labels.label(section, Grouping.MONTH)
    }

    private companion object {
        const val ZOOM_STEP = 1.25f
        const val TILE_GAP_DP = 0.5f

        /** The anchor photo lands a third down the screen after a zoom. */
        const val ANCHOR_HEIGHT_DIVISOR = 3
        const val AUTOSCROLL_EDGE = 0.1f
        const val AUTOSCROLL_PX = 24
        const val ITEM_CACHE = 40
    }
}
