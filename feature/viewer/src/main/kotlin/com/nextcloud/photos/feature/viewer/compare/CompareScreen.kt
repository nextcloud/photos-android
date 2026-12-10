/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.compare

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.compare.CompareLayout
import com.nextcloud.photos.core.domain.compare.CompareZoom
import com.nextcloud.photos.core.domain.compare.Extent
import com.nextcloud.photos.core.domain.compare.Fraction
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.ui.CullingFeedbackOverlay
import com.nextcloud.photos.core.ui.CullingKeys
import com.nextcloud.photos.core.ui.CullingMarkPill
import com.nextcloud.photos.core.ui.CullingProblemDialog
import com.nextcloud.photos.core.ui.CullingUiState
import com.nextcloud.photos.core.ui.CullingViewModel
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.core.ui.KeyShortcuts
import com.nextcloud.photos.core.ui.ShortcutGroup
import com.nextcloud.photos.core.ui.cullingDescription
import com.nextcloud.photos.core.ui.cullingShortcuts
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.ViewerImage

/**
 * 2-up and 4-up comparison with synchronised zoom and pan (SPEC §7.8, as iOS `CompareView`, iOS SPEC §15.2): two
 * photos side by side (one above the other in a tall window), three or four in a 2 × 2 grid. Pinch, a double tap, Z
 * or the toolbar zoom all of them; arrows move the focus; P X U 0–5 rate the photo with the focus; "Keep this one"
 * (Enter) picks it and rejects the others after a confirmation.
 */
@Composable
fun CompareRoute(
    fileIds: List<Long>,
    image: ViewerImage,
    onClose: () -> Unit,
    viewModel: CompareViewModel = hiltViewModel(),
    culling: CullingViewModel = hiltViewModel(),
) {
    LaunchedEffect(fileIds) { viewModel.load(fileIds) }
    val items by viewModel.items.collectAsStateWithLifecycle()
    val cullingState by culling.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)
    CullingProblemDialog(cullingState.problem, culling::dismissProblem)
    val loaded = items ?: return
    if (loaded.size < CompareLayout.MIN_PHOTOS) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    CompareScreen(
        items = loaded,
        image = image,
        culling = CompareCulling(
            state = cullingState,
            onApply = culling::apply,
            onUndo = culling::undo,
            onFeedbackDone = culling::clearFeedback,
        ),
        onClose = onClose,
    )
}

/** Ratings in the compare view; [state] without system tags offers none. */
internal class CompareCulling(
    val state: CullingUiState,
    val onApply: (CullingCommand, List<Long>) -> Unit,
    val onUndo: () -> Boolean = { false },
    val onFeedbackDone: (Long) -> Unit = {},
) {
    /** Own photos only: others' shared photos can't be rated (SH-3). */
    fun rates(items: List<MediaItem>): Boolean = state.available && items.all { it.isInOwnFiles }
}

/** The compare view's keys besides the rating keys (SPEC §6.6, as iOS). */
private enum class CompareKey {
    LEFT,
    RIGHT,
    UP,
    DOWN,
    ACTUAL,
    KEEP,
    CLOSE,
    UNDO,
    ;

    companion object {
        val MAP = KeyMap(
            listOf(
                KeyBinding(LEFT, KeyEvent.KEYCODE_DPAD_LEFT, listed = false),
                KeyBinding(RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, listed = false),
                KeyBinding(UP, KeyEvent.KEYCODE_DPAD_UP, listed = false),
                KeyBinding(DOWN, KeyEvent.KEYCODE_DPAD_DOWN, listed = false),
                KeyBinding(ACTUAL, KeyEvent.KEYCODE_Z),
                KeyBinding(KEEP, KeyEvent.KEYCODE_ENTER),
                KeyBinding(KEEP, KeyEvent.KEYCODE_NUMPAD_ENTER, listed = false),
                KeyBinding(CLOSE, KeyEvent.KEYCODE_ESCAPE),
                KeyBinding(UNDO, KeyEvent.KEYCODE_Z, ctrl = true),
            ),
        )
    }
}

@Suppress("LongMethod") // the view, its keys and its confirmation, as iOS `CompareView`
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompareScreen(
    items: List<MediaItem>,
    image: ViewerImage,
    culling: CompareCulling?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialZoom: CompareZoom = CompareZoom(),
) {
    var focused by rememberSaveable { mutableIntStateOf(0) }
    var zoom by remember { mutableStateOf(initialZoom) }
    var columns by remember { mutableIntStateOf(1) }
    var paneDp by remember { mutableStateOf(Extent(1.0, 1.0)) }
    var confirmKeep by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density.toDouble()
    val rates = culling != null && culling.rates(items)
    val canKeep = rates && items.size >= CompareLayout.MIN_PHOTOS
    focused = focused.coerceIn(0, items.lastIndex)
    val toggleActual = { index: Int ->
        focused = index
        zoom = if (zoom.isZoomed) {
            CompareZoom()
        } else {
            val target = CompareLayout.actualPixelsZoom(pixelsOf(items[index]), paneDp, density)
            zoom.zoomedTo(maxOf(target, CompareZoom.MIN_ACTUAL))
        }
    }
    CompareKeys(
        rates = rates,
        onMove = { dx, dy -> focused = CompareLayout.move(focused, items.size, columns, dx, dy) },
        onActual = { toggleActual(focused) },
        onKeep = { canKeep.also { if (it) confirmKeep = true } },
        onClose = onClose,
        onCull = { command -> culling?.onApply?.invoke(command, listOf(items[focused].fileId)) },
        onUndo = { culling?.onUndo?.invoke() == true },
    )
    val currentZoom by rememberUpdatedState(zoom)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = { Text(pluralStringResource(R.plurals.compare_title, items.size, items.size)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.compare_close))
                    }
                },
                actions = {
                    IconButton(onClick = { toggleActual(focused) }) {
                        Icon(
                            if (zoom.isZoomed) Icons.Outlined.ZoomOutMap else Icons.Outlined.ZoomIn,
                            contentDescription = stringResource(
                                if (zoom.isZoomed) R.string.compare_fit else R.string.compare_actual,
                            ),
                        )
                    }
                    if (canKeep) {
                        IconButton(onClick = { confirmKeep = true }) {
                            Icon(Icons.Outlined.Verified, contentDescription = stringResource(R.string.compare_keep))
                        }
                    }
                },
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxSize()) {
                val area = Extent(maxWidth.value.toDouble(), maxHeight.value.toDouble())
                val (cols, rows) = CompareLayout.grid(items.size, area)
                val pane = Extent(
                    (area.width - SPACING_DP * (cols - 1)) / cols,
                    (area.height - SPACING_DP * (rows - 1)) / rows,
                )
                LaunchedEffect(cols, pane) {
                    columns = cols
                    paneDp = pane
                }
                Column(verticalArrangement = Arrangement.spacedBy(SPACING_DP.dp)) {
                    repeat(rows) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(SPACING_DP.dp)) {
                            repeat(cols) { column ->
                                val index = row * cols + column
                                val paneModifier = Modifier.size(pane.width.dp, pane.height.dp)
                                val item = items.getOrNull(index)
                                if (item == null) {
                                    Spacer(paneModifier)
                                } else {
                                    ComparePane(
                                        item = item,
                                        index = index,
                                        count = items.size,
                                        mark = culling?.takeIf { rates }?.state?.mark(item.fileId),
                                        focused = index == focused,
                                        zoom = zoom,
                                        pane = pane,
                                        image = image,
                                        onFocus = { focused = index },
                                        onToggle = { toggleActual(index) },
                                        onGesture = { panPx, factor ->
                                            focused = index
                                            zoom = gestured(currentZoom, item, pane, panPx / density.toFloat(), factor)
                                        },
                                        modifier = paneModifier,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        culling?.let { CullingFeedbackOverlay(it.state.feedback, it.onFeedbackDone, Modifier.fillMaxSize()) }
    }
    if (confirmKeep && culling != null) {
        KeepDialog(
            others = items.size - 1,
            onConfirm = {
                confirmKeep = false
                val winner = items[focused]
                culling.onApply(CullingCommand.Flag(CullingFlag.PICK), listOf(winner.fileId))
                culling.onApply(
                    CullingCommand.Flag(CullingFlag.REJECT),
                    items.filter { it.fileId != winner.fileId }.map { it.fileId },
                )
            },
            onDismiss = { confirmKeep = false },
        )
    }
}

/** The zoom after a pinch by [factor] and a drag by [panDp] on [item]'s pane: the same spot stays in every middle. */
private fun gestured(zoom: CompareZoom, item: MediaItem, pane: Extent, panDp: Offset, factor: Float): CompareZoom {
    val next = zoom.zoomedTo(zoom.zoom * factor)
    if (!next.isZoomed || panDp == Offset.Zero) return next
    val pixels = pixelsOf(item)
    val fit = CompareLayout.fitScale(pixels, pane)
    val shown = Extent(pixels.width * fit * next.zoom, pixels.height * fit * next.zoom)
    if (shown.width <= 0 || shown.height <= 0) return next
    val moved = Fraction(next.center.x - panDp.x / shown.width, next.center.y - panDp.y / shown.height)
    return next.copy(center = CompareLayout.clampedCenter(moved, shown, pane))
}

/** The photo's size in pixels as the server says; a square while it is not known. */
private fun pixelsOf(item: MediaItem): Extent {
    val width = item.width?.takeIf { it > 0 } ?: return Extent(1.0, 1.0)
    val height = item.height?.takeIf { it > 0 } ?: return Extent(1.0, 1.0)
    return Extent(width.toDouble(), height.toDouble())
}

/** One photo, zoomed and panned like the others; the focus is a frame around it. */
@Suppress("LongParameterList") // the pane's photo, its place among the others and the shared zoom
@Composable
private fun ComparePane(
    item: MediaItem,
    index: Int,
    count: Int,
    mark: CullingMark?,
    focused: Boolean,
    zoom: CompareZoom,
    pane: Extent,
    image: ViewerImage,
    onFocus: () -> Unit,
    onToggle: () -> Unit,
    onGesture: (pan: Offset, factor: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val pixels = pixelsOf(item)
    val fit = CompareLayout.fitScale(pixels, pane)
    val shown = Extent(pixels.width * fit * zoom.zoom, pixels.height * fit * zoom.zoom)
    val center = CompareLayout.clampedCenter(zoom.center, shown, pane)
    val currentFocus by rememberUpdatedState(onFocus)
    val currentToggle by rememberUpdatedState(onToggle)
    val currentGesture by rememberUpdatedState(onGesture)
    val label = buildString {
        append(resources.getString(R.string.compare_pane, index + 1, count))
        mark?.takeIf { !it.isEmpty }?.let { append(", ").append(cullingDescription(resources, it)) }
    }
    Box(
        modifier
            .clipToBounds()
            .then(if (focused) Modifier.border(FOCUS_DP.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .semantics {
                contentDescription = label
                selected = focused
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { currentFocus() }, onDoubleTap = { currentToggle() })
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ -> currentGesture(pan, gestureZoom) }
            },
    ) {
        image.Content(
            item = item,
            zoomed = zoom.isZoomed,
            local = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.zoom.toFloat()
                scaleY = zoom.zoom.toFloat()
                translationX = (shown.width * (HALF - center.x)).dp.toPx()
                translationY = (shown.height * (HALF - center.y)).dp.toPx()
            },
        )
        mark?.let { CullingMarkPill(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod") // one callback and one branch per kind of key
@Composable
private fun CompareKeys(
    rates: Boolean,
    onMove: (dx: Int, dy: Int) -> Unit,
    onActual: () -> Unit,
    onKeep: () -> Boolean,
    onClose: () -> Unit,
    onCull: (CullingCommand) -> Unit,
    onUndo: () -> Boolean,
) {
    val resources = LocalResources.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val title = stringResource(R.string.compare_keys_title)
    val group = remember(title, resources, rates) { compareShortcuts(title, resources, rates) }
    KeyShortcuts(group) { press ->
        val command = CullingKeys.command(press)
        if (rates && command != null) {
            onCull(command)
            return@KeyShortcuts true
        }
        val side = if (rtl) -1 else 1
        when (CompareKey.MAP.command(press)) {
            CompareKey.LEFT -> true.also { onMove(-side, 0) }
            CompareKey.RIGHT -> true.also { onMove(side, 0) }
            CompareKey.UP -> true.also { onMove(0, -1) }
            CompareKey.DOWN -> true.also { onMove(0, 1) }
            CompareKey.ACTUAL -> true.also { onActual() }
            CompareKey.KEEP -> onKeep()
            CompareKey.CLOSE -> true.also { onClose() }
            CompareKey.UNDO -> onUndo()
            null -> false
        }
    }
}

/** The compare view's entry in the system's shortcut list; with the rating keys where it rates. */
private fun compareShortcuts(title: String, resources: android.content.res.Resources, rates: Boolean): ShortcutGroup {
    val own = CompareKey.MAP.group(title) { key ->
        when (key) {
            CompareKey.ACTUAL -> resources.getString(R.string.compare_actual)
            CompareKey.KEEP -> resources.getString(R.string.compare_keep)
            CompareKey.CLOSE -> resources.getString(R.string.compare_close)
            CompareKey.UNDO -> resources.getString(R.string.compare_undo)
            else -> null
        }
    }
    return if (rates) own.copy(shortcuts = own.shortcuts + cullingShortcuts(resources).shortcuts) else own
}

/** "Keep this photo and reject the other 3?" (as iOS's confirmation). */
@Composable
private fun KeepDialog(others: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.compare_keep_title, others, others)) },
        text = { Text(stringResource(R.string.compare_keep_message)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.compare_keep_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.compare_cancel)) } },
    )
}

private const val SPACING_DP = 2.0
private const val FOCUS_DP = 2
private const val HALF = 0.5
