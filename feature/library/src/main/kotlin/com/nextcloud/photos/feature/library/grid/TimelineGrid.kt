/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.zoom.LibraryZoomGesture
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.ui.LocalCovered
import com.nextcloud.photos.core.ui.LocalTileLocators
import com.nextcloud.photos.core.ui.TileLocator
import com.nextcloud.photos.feature.library.R
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.exp

/** Smallest and largest column count of the phone grid (SPEC §6.4). */
const val MIN_COLUMNS = 3
const val MAX_COLUMNS = 9

/** Day headers when zoomed in, month headers when zoomed out. */
fun groupingFor(columns: Int): Grouping = if (columns <= DAY_HEADER_MAX_COLUMNS) Grouping.DAY else Grouping.MONTH

private const val DAY_HEADER_MAX_COLUMNS = 5

/** Header texts in the device's language and time zone. */
@Composable
fun rememberHeaderLabels(): HeaderLabels {
    val words = HeaderLabels.Words(stringResource(R.string.library_today), stringResource(R.string.library_yesterday))
    return remember(words) { HeaderLabels({ LocalDate.now(ZoneId.systemDefault()) }, Locale.getDefault(), words) }
}

/**
 * Scroll the grid to a photo, its row centred [offsetPx] from the top (a third down when null); with [withHeader] its
 * section header goes to the top instead when the photo is the first of its section. A new [id] asks again.
 */
data class GridScrollRequest(
    val fileId: Long,
    val offsetPx: Int? = null,
    val withHeader: Boolean = false,
    val id: Long = 0,
)

/** What the zoom levels ask of the grid underneath them (SPEC §6.4). */
class TimelineGridController {
    internal var layout: TimelineGridLayout? = null

    /** The photo at the top of the grid, or null when the grid is empty or not laid out. */
    fun topPhotoId(): Long? = layout?.topPhotoId()

    /** The window bounds of the photo tiles on screen, by file id (the zoom morph). */
    fun visibleTiles(): Map<Long, Rect> = layout?.tiles?.visibleBounds().orEmpty()

    /** Whether the grid has scrolled for the [GridScrollRequest] with [id] (or a later one). */
    fun scrolled(id: Long): Boolean = (layout?.scrolledRequest ?: -1) >= id
}

/**
 * Where the grid is scrolled to: the first visible item by [GridItem.stableId] and how far its top is above the top of
 * the grid. Survives the grid leaving the composition, for example while the viewer is open.
 */
class GridScrollPosition(var anchorId: Long? = null, var offsetPx: Int = 0) {
    internal fun capture(manager: GridLayoutManager, items: List<GridItem>) {
        val position = manager.findFirstVisibleItemPosition()
        anchorId = items.getOrNull(position)?.stableId
        offsetPx = manager.findViewByPosition(position)?.let { manager.paddingTop - manager.getDecoratedTop(it) } ?: 0
    }

    internal fun restore(manager: GridLayoutManager, items: List<GridItem>) {
        val position = items.indexOfFirst { it.stableId == anchorId }
        if (position >= 0) manager.scrollToPositionWithOffset(position, -offsetPx)
    }

    companion object {
        val Saver: Saver<GridScrollPosition, List<Long>> = Saver(
            save = { position -> position.anchorId?.let { listOf(it, position.offsetPx.toLong()) } ?: emptyList() },
            restore = { saved -> GridScrollPosition(saved.getOrNull(0), saved.getOrNull(1)?.toInt() ?: 0) },
        )
    }
}

/**
 * The timeline grid: a RecyclerView hosted in Compose for scroll performance with 100 000 items (SPEC §2, §6.4), pinch
 * to change the column count with the photo under the fingers kept in place, and the date scrubber. The scroll position
 * is kept when the grid comes back, for example after closing the viewer.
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
    zoom: GridZoom = GridZoom(),
    pointer: GridPointer = GridPointer(),
    alwaysSelecting: Boolean = false,
    marks: Map<Long, CullingMark> = emptyMap(),
    tileActions: (GridItem.Photo) -> List<TileAction> = { emptyList() },
) {
    val colors = GridColors(
        placeholder = MaterialTheme.colorScheme.surfaceVariant.toArgb(),
        headerText = MaterialTheme.colorScheme.onSurface.toArgb(),
        background = MaterialTheme.colorScheme.surface.toArgb(),
        selection = MaterialTheme.colorScheme.primary.toArgb(),
    )
    val context = LocalContext.current
    val currentOnColumns = rememberUpdatedState(onColumnsChange)
    val currentOnClick = rememberUpdatedState(onPhotoClick)
    val currentDescribe = rememberUpdatedState(describe)
    val currentTileActions = rememberUpdatedState(tileActions)
    val currentOnSelection = rememberUpdatedState(onSelectionChange)
    val currentOnPinchOut = rememberUpdatedState(zoom.onPinchOut)
    val labels = rememberHeaderLabels()
    val scrollPosition = rememberSaveable(saver = GridScrollPosition.Saver) { GridScrollPosition() }
    // The viewer opens out of a tile and closes into one (SPEC §6.2).
    val locators = LocalTileLocators.current
    val locator = remember { GridTileLocator() }
    DisposableEffect(locators, locator) {
        locators.register(locator)
        onDispose { locators.unregister(locator) }
    }
    val obscured = LocalCovered.current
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
                onPinchOut = { fileId, focusY -> currentOnPinchOut.value?.invoke(fileId, focusY) ?: false },
            ).also {
                it.scrollPosition = scrollPosition
                it.tileActions = { photo -> currentTileActions.value(photo) }
                zoom.controller?.layout = it
                locator.layout = it
            }
        },
        update = { layout ->
            zoom.controller?.layout = layout
            layout.images = images
            layout.show(items, columns, zoom.scrollTo)
            layout.select(selection, alwaysSelecting)
            layout.marks = marks
            layout.pointer = pointer
            layout.showCursor(pointer.cursor)
            layout.cover(zoom.covered || obscured, zoom.bottomPaddingPx)
            locator.covered = zoom.covered
        },
        onRelease = { layout ->
            if (zoom.controller?.layout === layout) zoom.controller.layout = null
            if (locator.layout === layout) locator.layout = null
        },
    )
}

/** The grid's tiles for the tile ↔ viewer transition; none while another zoom level covers the grid. */
private class GridTileLocator : TileLocator {
    var layout: TimelineGridLayout? = null
    var covered = false

    override fun tileBounds(fileId: Long): Rect? = if (covered) null else layout?.tiles?.bounds(fileId)

    override fun reveal(fileId: Long) {
        if (!covered) layout?.tiles?.reveal(fileId)
    }

    override fun hide(fileId: Long?) {
        layout?.tiles?.hide(fileId)
    }
}

/**
 * The grid as the All Photos zoom level (SPEC §6.4).
 *
 * @param onPinchOut a pinch out at the most columns, with the photo under the fingers and their height; returns
 *   whether it was taken (the grid then ignores the rest of the pinch)
 * @param covered the cards of another level are drawn over the grid: hidden from TalkBack, scroll position kept
 */
data class GridZoom(
    val controller: TimelineGridController? = null,
    val scrollTo: GridScrollRequest? = null,
    val onPinchOut: ((fileId: Long?, focusY: Float) -> Boolean)? = null,
    val covered: Boolean = false,
    val bottomPaddingPx: Int = 0,
)

/**
 * Keyboard and mouse in the grid (SPEC §6.6).
 *
 * @param cursor the photo with the keyboard cursor, scrolled into view when it changes; null hides the cursor
 * @param onCursorChange a click on a photo while the cursor shows moves it there
 * @param onContextMenu a right click on a photo, at its position in the grid
 * @param onDragOut the photos a mouse drags out of the grid; the content URIs of their originals for other apps
 */
data class GridPointer(
    val cursor: Long? = null,
    val onCursorChange: (Long) -> Unit = {},
    val onContextMenu: (GridItem.Photo, x: Float, y: Float) -> Unit = { _, _, _ -> },
    val onDragOut: (List<GridItem.Photo>) -> ClipData? = { null },
)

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
    private val onPinchOut: (fileId: Long?, focusY: Float) -> Boolean = { _, _ -> false },
) : FrameLayout(context) {

    /** Keyboard cursor, right click and drag out (SPEC §6.6). */
    var pointer = GridPointer()

    /** The tiles' image loader; it changes with the account. */
    var images: TileImageLoader
        get() = adapter.images
        set(value) {
            adapter.images = value
        }

    private val adapter: TimelineAdapter = TimelineAdapter(
        images = images,
        labels = labels,
        colors = colors,
        describe = describe,
        onPhotoClick = { photo, _ -> onTileClick(photo) },
        onPhotoLongClick = { photo, position -> startDragSelection(photo, position) },
        onHeaderClick = { header -> toggleSection(header) },
        onPhotoCheck = { photo -> onSelectionChange(adapter.toggled(photo.entry.fileId)) },
        tileActions = { photo -> tileActions(photo) },
    )

    /** TalkBack's actions on a tile (SPEC §6.5). */
    var tileActions: (GridItem.Photo) -> List<TileAction> = { emptyList() }

    /** The photo a Shift-click selects from: the last one clicked, or the keyboard cursor (SPEC §6.6). */
    private var anchor: Long? = null

    // Drag-to-select (SPEC §6.4): the range from the long-pressed tile to the tile under the finger.
    private var dragStart = RecyclerView.NO_POSITION
    private var dragBase: Set<Long> = emptySet()

    private val layoutManager = GridLayoutManager(context, MIN_COLUMNS + 1)
    private val recycler = RecyclerView(context)
    private val mouse = GridMouse(recycler, adapter) { pointer }

    /** Its tiles for the tile ↔ viewer transition (SPEC §6.2). */
    val tiles = GridTiles(recycler, layoutManager, adapter)
    private val scrubber = DateScrubber(context, colors)
    private val live = LiveZoom(recycler)
    private var columns = 0
    private var pinchAnchor: Int = RecyclerView.NO_POSITION

    private var pinching = false
    private var handledScroll: GridScrollRequest? = null

    /** The id of the last [GridScrollRequest] the grid scrolled for. */
    var scrolledRequest = -1L
        private set

    /** Kept up to date while scrolling; a saved one is scrolled back to once the first list is laid out. */
    var scrollPosition = GridScrollPosition()
        set(value) {
            field = value
            restorePending = value.anchorId != null
        }
    private var restorePending = false

    init {
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) =
                if (adapter.getItemViewType(position) == TimelineAdapter.HEADER) layoutManager.spanCount else 1
        }
        // Found by the benchmarks (SPEC §13) as …:id/timeline_grid.
        recycler.id = R.id.timeline_grid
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
                if (!restorePending) scrollPosition.capture(layoutManager, adapter.currentList)
            }
        })
        scrubber.onScrub = { fraction ->
            val count = adapter.itemCount
            if (count > 0) layoutManager.scrollToPositionWithOffset((fraction * (count - 1)).toInt(), 0)
        }
        scrubber.bubbleText = { fraction -> monthAt(fraction) }

        val detector = PinchDetector(
            minSpanPx = resources.displayMetrics.density * MIN_PINCH_SPAN_DP,
            listener = object : PinchDetector.Listener {
                private var accumulated = 1f

                /** The pinch went on to the days; the rest of it is theirs. */
                private var handedOver = false

                override fun onPinchBegin(focusX: Float, focusY: Float) {
                    accumulated = 1f
                    handedOver = false
                    pinching = true
                    live.begin(focusX, focusY)
                    val child = recycler.findChildViewUnder(focusX, focusY)
                    pinchAnchor = child?.let { recycler.getChildAdapterPosition(it) }
                        ?: layoutManager.findFirstVisibleItemPosition()
                }

                override fun onPinch(scaleFactor: Float, focusY: Float) {
                    if (handedOver) return
                    accumulated *= scaleFactor
                    lastFocusY = focusY
                    live.scaleBy(scaleFactor)
                    zoomBy(accumulated)
                }

                /** A quick pinch goes on by its speed: one more step when that carries it far enough (iOS §15.5). */
                override fun onPinchEnd(scale: Float, velocity: Double) {
                    pinching = false
                    if (!handedOver) {
                        val carried = LibraryZoomGesture.carried(scale.toDouble(), velocity)
                        zoomBy(accumulated * exp(carried).toFloat())
                    }
                    live.settle()
                }

                private var lastFocusY = 0f

                /** Moves one column step once the pinch since the last step went beyond [ZOOM_STEP]. */
                private fun zoomBy(factor: Float) {
                    if (factor < 1 / ZOOM_STEP && columns >= MAX_COLUMNS) {
                        // Out of the densest step: on to the days (SPEC §6.4, iOS §15.5).
                        handedOver = onPinchOut(photoIdAt(pinchAnchor), lastFocusY)
                        accumulated = 1f
                        if (handedOver) live.settle()
                        return
                    }
                    val next = when {
                        factor > ZOOM_STEP -> columns - 1
                        factor < 1 / ZOOM_STEP -> columns + 1
                        else -> return
                    }.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
                    accumulated = 1f
                    if (next != columns) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        onColumnsChange(next)
                    }
                }
            },
        )
        recycler.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (mouse.onTouch(e)) return true
                detector.onTouchEvent(e)
                if (dragStart != RecyclerView.NO_POSITION) {
                    dragTo(e)
                    return true
                }
                return detector.isInProgress
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                if (mouse.taken) {
                    if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                        mouse.onTouch(e)
                    }
                    return
                }
                detector.onTouchEvent(e)
                if (dragStart != RecyclerView.NO_POSITION) dragTo(e)
            }
        })
    }

    /** The tiles' ratings and flags (SPEC §7.8). */
    var marks: Map<Long, CullingMark>
        get() = adapter.marks
        set(value) = adapter.updateMarks(value)

    /** Shows [selection]; selection mode while something is selected, or always with [always] (a picker, AL-4). */
    fun select(selection: Set<Long>, always: Boolean = false) =
        adapter.updateSelection(always || selection.isNotEmpty(), selection)

    /** A click: Ctrl selects or deselects one photo, Shift the photos from the last click (SPEC §6.6). */
    private fun onTileClick(photo: GridItem.Photo) {
        val id = photo.entry.fileId
        val from = anchor
        if (adapter.cursor != null) pointer.onCursorChange(id)
        when {
            mouse.downMeta and KeyEvent.META_SHIFT_ON != 0 && from != null ->
                onSelectionChange(adapter.selection + GridCursor.range(adapter.currentList, from, id))

            mouse.downMeta and KeyEvent.META_CTRL_ON != 0 || adapter.selectionMode -> {
                anchor = id
                onSelectionChange(adapter.toggled(id))
            }

            else -> {
                anchor = id
                onOpen(photo)
            }
        }
    }

    /** Shows the keyboard cursor on [fileId] and scrolls it into view when it moved there. */
    fun showCursor(fileId: Long?) {
        if (fileId == adapter.cursor) return
        adapter.updateCursor(fileId)
        if (fileId == null) return
        anchor = fileId
        val position = adapter.currentList.indexOfFirst { it is GridItem.Photo && it.entry.fileId == fileId }
        if (position < 0) return
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION || position < first || position > last) {
            layoutManager.scrollToPosition(position)
        }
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

    /** Another zoom level covers the grid: TalkBack skips it, and the last rows clear the zoom picker. */
    fun cover(covered: Boolean, bottomPaddingPx: Int) {
        val access = if (covered) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        if (importantForAccessibility != access) importantForAccessibility = access
        if (recycler.paddingBottom != bottomPaddingPx) {
            recycler.clipToPadding = false
            recycler.setPadding(0, 0, 0, bottomPaddingPx)
        }
    }

    fun topPhotoId(): Long? = photoIdAt(layoutManager.findFirstVisibleItemPosition())

    /** The photo at [position], or the first one after it when that is a header. */
    private fun photoIdAt(position: Int): Long? {
        val list = adapter.currentList
        if (position !in list.indices) return null
        return (list[position] as? GridItem.Photo ?: list.getOrNull(position + 1) as? GridItem.Photo)?.entry?.fileId
    }

    fun show(items: List<GridItem>, newColumns: Int, scrollTo: GridScrollRequest? = null) {
        val columnsChanged = newColumns != columns
        val request = scrollTo?.takeIf { it != handledScroll }
        handledScroll = scrollTo
        val anchorId = if (columnsChanged && columns != 0) anchorStableId() else null
        // A step during the pinch: the new tiles come in at the size the old ones had on screen, under the fingers.
        val step = pinching && columnsChanged && columns != 0
        if (step) live.scaleBy(newColumns.toFloat() / columns)
        if (columnsChanged) {
            columns = newColumns
            layoutManager.spanCount = newColumns
            adapter.tileSizePx =
                if (width > 0) width / newColumns else resources.displayMetrics.widthPixels / newColumns
        }
        adapter.submitList(items) {
            scrubber.years = yearFractions(items)
            when {
                request != null -> {
                    restorePending = false
                    scrollToPhoto(items, request)
                    scrolledRequest = request.id
                }

                restorePending -> {
                    restorePending = false
                    scrollPosition.restore(layoutManager, items)
                }

                else -> anchorId?.let {
                    val offset = if (step) recycler.pivotY.toInt() else null
                    scrollToPhoto(items, GridScrollRequest(it, offsetPx = offset))
                }
            }
        }
    }

    private fun scrollToPhoto(items: List<GridItem>, request: GridScrollRequest) {
        val fileId = request.fileId
        val position = items.indexOfFirst {
            it is GridItem.Photo && (it.entry.fileId == fileId || fileId in it.entry.stackMembers)
        }
        if (position < 0) return
        if (request.withHeader && items.getOrNull(position - 1) is GridItem.Header) {
            layoutManager.scrollToPositionWithOffset(position - 1, 0)
            return
        }
        val offset = request.offsetPx?.let { it - adapter.tileSizePx / 2 } ?: (height / ANCHOR_HEIGHT_DIVISOR)
        layoutManager.scrollToPositionWithOffset(position, offset.coerceAtLeast(0))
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

        /** Fingers closer than this do not scale; small spans make tiny moves look like big pinches. */
        const val MIN_PINCH_SPAN_DP = 16f
        const val TILE_GAP_DP = 0.5f

        /** The anchor photo lands a third down the screen after a zoom. */
        const val ANCHOR_HEIGHT_DIVISOR = 3
        const val AUTOSCROLL_EDGE = 0.1f
        const val AUTOSCROLL_PX = 24
        const val ITEM_CACHE = 40
    }
}

/**
 * The live zoom while pinching (SPEC §6.4, as iOS and Google Photos): the grid follows the fingers around them, and a
 * column step keeps the photos the size they are on screen (the new layout comes in scaled, then settles). Off with
 * animations off.
 */
private class LiveZoom(private val view: android.view.View) {
    private var scale = 1f

    private val enabled: Boolean
        get() = android.provider.Settings.Global.getFloat(
            view.context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f

    fun begin(focusX: Float, focusY: Float) {
        view.animate().cancel()
        view.pivotX = focusX
        view.pivotY = focusY
    }

    /** Scales by [factor] around the fingers, within a little more than one column step either way. */
    fun scaleBy(factor: Float) {
        if (!enabled) return
        scale = (scale * factor).coerceIn(1 / LIMIT, LIMIT)
        view.scaleX = scale
        view.scaleY = scale
    }

    /** The fingers are up: the grid settles at its size. */
    fun settle() {
        scale = 1f
        if (view.scaleX == 1f && view.scaleY == 1f) return
        view.animate().scaleX(1f).scaleY(1f).setDuration(SETTLE_MS).start()
    }

    private companion object {
        /** A column step (1.25) and a little more. */
        const val LIMIT = 1.25f * 1.15f
        const val SETTLE_MS = 180L
    }
}
