/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.ColorMixer
import com.nextcloud.photos.core.domain.editing.CurveChannel
import com.nextcloud.photos.core.domain.editing.CurvePoint
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import com.nextcloud.photos.core.domain.editing.ToneCurve
import com.nextcloud.photos.core.domain.editing.ToneCurves
import com.nextcloud.photos.core.editing.RecipeRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** The small pictures of presets and filters, for tests that wait for them. */
internal const val THUMBNAIL_TAG = "editor-thumbnail"

/** Long edge of the small pictures of presets and filters (as iOS). */
private const val THUMBNAIL_PIXELS = 160
private val THUMBNAIL_SIZE = 72.dp
private val SWATCH_SIZE = 28.dp
private val SWATCH_TARGET = 48.dp
private val POINT_SIZE = 7.dp
private val POINT_SLOP = 22.dp

/** A point dragged this far above or below the curve's square is removed (as iOS). */
private val REMOVE_DISTANCE = 40.dp
private const val CURVE_SAMPLES = 96
private const val GRID_STEPS = 4
private const val ACCESSIBLE_STEP = 0.02
private const val MIDDLE = 0.5
private const val SWATCH_SATURATION = 0.85f
private const val SWATCH_VALUE = 0.9f
private const val GRID_ALPHA = 0.3f
private const val MAX_CURVE_WIDTH = 280

/** The tool bar (as iOS's): an icon and a name per tool, scrolling sideways when it does not fit. */
@Composable
internal fun ToolBar(tool: EditorTool, onTool: (EditorTool) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        EditorTool.entries.forEach { entry ->
            val selected = entry == tool
            val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) color.copy(alpha = 0.15f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onTool(entry) })
                    .widthIn(min = 64.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(entry.icon, contentDescription = null, tint = color)
                Text(
                    stringResource(entry.title),
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    maxLines = 1,
                )
            }
        }
    }
}

private val EditorTool.icon: ImageVector
    get() = when (this) {
        EditorTool.ADJUST -> Icons.Default.Tune
        EditorTool.CROP -> Icons.Default.Crop
        EditorTool.ERASE -> Icons.Default.AutoFixNormal
        EditorTool.PRESETS -> Icons.Default.AutoAwesome
        EditorTool.FILTERS -> Icons.Default.FilterVintage
        EditorTool.CURVES -> Icons.Default.ShowChart
        EditorTool.COLOR -> Icons.Default.Palette
        EditorTool.MASKS -> Icons.Default.Layers
    }

internal val EditorTool.title: Int
    get() = when (this) {
        EditorTool.ADJUST -> R.string.editor_tool_adjust
        EditorTool.CROP -> R.string.editor_tool_crop
        EditorTool.ERASE -> R.string.editor_tool_erase
        EditorTool.PRESETS -> R.string.editor_tool_presets
        EditorTool.FILTERS -> R.string.editor_tool_filters
        EditorTool.CURVES -> R.string.editor_tool_curves
        EditorTool.COLOR -> R.string.editor_tool_color
        EditorTool.MASKS -> R.string.editor_tool_masks
    }

/**
 * Small pictures of [source] with each of [looks] (key → edit), made off the main thread; each shows when all are
 * ready. Empty while there is no picture.
 */
@Composable
internal fun rememberThumbnails(source: Bitmap?, looks: Map<String, PhotoEdits>): Map<String, ImageBitmap> {
    val thumbnails by produceState(emptyMap<String, ImageBitmap>(), source, looks) {
        if (source == null) return@produceState
        value = withContext(Dispatchers.Default) {
            val longEdge = max(source.width, source.height)
            val factor = minOf(1f, THUMBNAIL_PIXELS.toFloat() / longEdge)
            val small = source.scale(
                max(1, (source.width * factor).roundToInt()),
                max(1, (source.height * factor).roundToInt()),
            )
            looks.mapValues { (_, edits) ->
                RecipeRenderer.renderLook(small, edits, useShader = false).asImageBitmap()
            }
        }
    }
    return thumbnails
}

/** A small picture with its name below; [selected] is outlined. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumbnail(
    name: String,
    image: ImageBitmap?,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val hint = stringResource(R.string.editor_preset_hint)
    Column(
        Modifier
            .width(THUMBNAIL_SIZE + 8.dp)
            .combinedClickable(onClickLabel = hint, onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val outline = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
        Box(
            Modifier
                .size(THUMBNAIL_SIZE)
                .clip(RoundedCornerShape(8.dp))
                .border(2.dp, outline, RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            image?.let {
                Image(
                    it,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(THUMBNAIL_SIZE).testTag(THUMBNAIL_TAG),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** The Filters tool: each filter on the photo as it is edited now, as a strip. */
@Composable
internal fun FiltersPanel(edits: PhotoEdits, source: Bitmap?, actions: EditorActions) {
    val looks = remember(edits.copy(filter = PhotoFilter.NONE)) {
        PhotoFilter.entries.associate { it.key to edits.withoutGeometry().copy(filter = it) }
    }
    val thumbnails = rememberThumbnails(source, looks)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PhotoFilter.entries.forEach { filter ->
            Thumbnail(
                name = stringResource(filter.title),
                image = thumbnails[filter.key],
                selected = edits.filter == filter,
                onClick = { actions.onChange { it.withFilter(filter) } },
            )
        }
    }
}

internal val PhotoFilter.title: Int
    get() = when (this) {
        PhotoFilter.NONE -> R.string.editor_filter_none
        PhotoFilter.VIVID -> R.string.editor_filter_vivid
        PhotoFilter.VIVID_WARM -> R.string.editor_filter_vivid_warm
        PhotoFilter.VIVID_COOL -> R.string.editor_filter_vivid_cool
        PhotoFilter.DRAMATIC -> R.string.editor_filter_dramatic
        PhotoFilter.MONO -> R.string.editor_filter_mono
        PhotoFilter.SILVERTONE -> R.string.editor_filter_silvertone
        PhotoFilter.NOIR -> R.string.editor_filter_noir
    }

/**
 * The Presets tool (as iOS `PresetsPanel`): the built-in looks and the user's own, each on this photo; tapping one
 * applies its look (crop and turns stay), a long press offers to delete one of the user's. "Save as Preset…" keeps the
 * current look.
 */
@Composable
internal fun PresetsPanel(state: EditorUiState, source: Bitmap?, actions: EditorActions) {
    val presets = state.presets
    val looks = remember(presets) { presets.associate { it.id to it.recipe.edits.withoutGeometry() } }
    val thumbnails = rememberThumbnails(source, looks)
    var naming by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<EditPreset?>(null) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { preset ->
            Thumbnail(
                name = presetName(preset),
                image = thumbnails[preset.id],
                selected = false,
                onClick = { actions.onChange { it.withPreset(preset) } },
                onLongClick = if (preset.isBuiltIn) null else ({ deleting = preset }),
            )
        }
    }
    if (state.canSavePreset) {
        TextButton(onClick = { naming = true }) { Text(stringResource(R.string.editor_save_preset)) }
    }
    if (naming) {
        PresetNameDialog(
            onSave = { name ->
                naming = false
                actions.onSavePreset(name)
            },
            onDismiss = { naming = false },
        )
    }
    deleting?.let { preset ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.editor_delete_preset_title, preset.name)) },
            text = { Text(stringResource(R.string.editor_delete_preset_message)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    actions.onDeletePreset(preset)
                }) { Text(stringResource(R.string.editor_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.editor_cancel)) }
            },
        )
    }
}

@Composable
private fun PresetNameDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_save_preset_title)) },
        text = {
            Column {
                Text(stringResource(R.string.editor_save_preset_message))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.editor_preset_name)) },
                    singleLine = true,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.editor_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/** A preset's name: the built-in ones in the user's language (by id, as iOS), the user's as they named them. */
@Composable
internal fun presetName(preset: EditPreset): String = when (preset.builtIn) {
    BuiltInPreset.VIVID -> stringResource(R.string.editor_preset_vivid)
    BuiltInPreset.WARM -> stringResource(R.string.editor_preset_warm)
    BuiltInPreset.COOL -> stringResource(R.string.editor_preset_cool)
    BuiltInPreset.MATTE -> stringResource(R.string.editor_preset_matte)
    BuiltInPreset.BLACK_AND_WHITE -> stringResource(R.string.editor_preset_black_and_white)
    BuiltInPreset.DRAMATIC_SKY -> stringResource(R.string.editor_preset_dramatic_sky)
    BuiltInPreset.PORTRAIT -> stringResource(R.string.editor_preset_portrait)
    BuiltInPreset.NIGHT -> stringResource(R.string.editor_preset_night)
    null -> preset.name
}

/**
 * The Curves tool (as iOS `CurvesPanel`): a channel picker (RGB, red, green, blue), Reset and the curve. Drag a point
 * to move it, tap the square to add one, double-tap a point (or drag it far above or below) to remove it.
 */
@Composable
internal fun CurvesPanel(curves: ToneCurves, channel: CurveChannel, actions: EditorActions) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            CurveChannel.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = entry == channel,
                    onClick = { actions.onChange { it.withCurveChannel(entry) } },
                    shape = SegmentedButtonDefaults.itemShape(index, CurveChannel.entries.size),
                    icon = {},
                ) { Text(stringResource(entry.title), maxLines = 1) }
            }
        }
        TextButton(onClick = { actions.onChange { it.resetCurve() } }, enabled = !curves[channel].isIdentity) {
            Text(stringResource(R.string.editor_reset))
        }
    }
    CurveEditor(
        curve = curves[channel],
        color = channel.color,
        channelName = stringResource(channel.title),
        onCurve = { curve -> actions.onChange { it.withCurve(curve) } },
        onDrag = { curve -> actions.onDrag { it.withCurve(curve) } },
        onDragEnd = actions.onDragEnd,
        modifier = Modifier.padding(16.dp, 8.dp).widthIn(max = MAX_CURVE_WIDTH.dp).fillMaxWidth().aspectRatio(1f),
    )
}

private val CurveChannel.title: Int
    get() = when (this) {
        CurveChannel.RGB -> R.string.editor_curve_rgb
        CurveChannel.RED -> R.string.editor_curve_red
        CurveChannel.GREEN -> R.string.editor_curve_green
        CurveChannel.BLUE -> R.string.editor_curve_blue
    }

private val CurveChannel.color: Color
    get() = when (this) {
        CurveChannel.RGB -> Color.White
        CurveChannel.RED -> Color(0xFFEF5350)
        CurveChannel.GREEN -> Color(0xFF66BB6A)
        CurveChannel.BLUE -> Color(0xFF42A5F5)
    }

/** One tone curve, drawn and edited in a square (as iOS `CurveEditor`). */
@Composable
internal fun CurveEditor(
    curve: ToneCurve,
    color: Color,
    channelName: String,
    onCurve: (ToneCurve) -> Unit,
    modifier: Modifier = Modifier,
    onDrag: (ToneCurve) -> Unit = onCurve,
    onDragEnd: () -> Unit = {},
) {
    val current by rememberUpdatedState(curve)
    val update by rememberUpdatedState(onCurve)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    val density = LocalDensity.current
    val slop = with(density) { POINT_SLOP.toPx() }
    val removeDistance = with(density) { REMOVE_DISTANCE.toPx() }
    val description = stringResource(R.string.editor_curve_description, channelName)
    val addPoint = stringResource(R.string.editor_curve_add_point)
    val raise = curve.points.indices.map { stringResource(R.string.editor_curve_raise_point, it + 1) }
    val lower = curve.points.indices.map { stringResource(R.string.editor_curve_lower_point, it + 1) }
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = GRID_ALPHA)
    Canvas(
        modifier
            .semantics {
                contentDescription = description
                customActions = curveActions({ current }, { update(it) }, addPoint, raise, lower)
            }
            .curveGestures({
                current
            }, CurveUpdates({ update(it) }, { drag(it) }, { dragEnd() }), slop, removeDistance),
    ) {
        val w = size.width
        val h = size.height
        for (step in 1 until GRID_STEPS) {
            val x = w * step / GRID_STEPS
            val y = h * step / GRID_STEPS
            drawLine(grid, Offset(x, 0f), Offset(x, h), 1f)
            drawLine(grid, Offset(0f, y), Offset(w, y), 1f)
        }
        drawLine(grid, Offset(0f, h), Offset(w, 0f), 1f)
        drawRect(grid, style = Stroke(1f))
        val samples = curve.table(CURVE_SAMPLES)
        val path = Path()
        samples.forEachIndexed { index, value ->
            val x = index.toFloat() / (samples.size - 1) * w
            val y = ((1 - value) * h).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx()))
        curve.points.forEach { point ->
            val center = Offset((point.x * w).toFloat(), ((1 - point.y) * h).toFloat())
            drawCircle(Color.White, POINT_SIZE.toPx(), center)
            drawCircle(Color.Black, POINT_SIZE.toPx(), center, style = Stroke(1.dp.toPx()))
        }
    }
}

/** TalkBack's way to edit a curve: add a point in the middle, raise or lower each point. */
private fun curveActions(
    curve: () -> ToneCurve,
    update: (ToneCurve) -> Unit,
    addPoint: String,
    raise: List<String>,
    lower: List<String>,
): List<CustomAccessibilityAction> = listOf(
    CustomAccessibilityAction(addPoint) {
        update(curve().adding(CurvePoint(MIDDLE, curve().value(MIDDLE))))
        true
    },
) + raise.indices.flatMap { index ->
    fun move(step: Double): Boolean {
        val point = curve().points.getOrNull(index) ?: return false
        update(curve().moving(index, CurvePoint(point.x, point.y + step)))
        return true
    }
    listOf(
        CustomAccessibilityAction(raise[index]) { move(ACCESSIBLE_STEP) },
        CustomAccessibilityAction(lower[index]) { move(-ACCESSIBLE_STEP) },
    )
}

/** A tap's change of a curve (a step to undo), a drag's changes (one step) and the end of a drag. */
private class CurveUpdates(val change: (ToneCurve) -> Unit, val drag: (ToneCurve) -> Unit, val end: () -> Unit)

/**
 * Taps and drags on a curve's square (as iOS `CurveEditor.drag`): tap adds a point, double-tap removes one, a drag
 * moves the point near its start (or a new one there); dragged [removeDistance] above or below, an inner point goes.
 */
private fun Modifier.curveGestures(
    curve: () -> ToneCurve,
    updates: CurveUpdates,
    slop: Float,
    removeDistance: Float,
): Modifier = pointerInput(Unit) {
    detectTapGestures(
        onDoubleTap = { position ->
            nearest(curve(), position, size.width.toFloat(), size.height.toFloat(), slop)
                ?.let { updates.change(curve().removing(it)) }
        },
        onTap = { position ->
            if (nearest(curve(), position, size.width.toFloat(), size.height.toFloat(), slop) == null) {
                updates.change(curve().adding(point(position, size.width.toFloat(), size.height.toFloat())))
            }
        },
    )
}.pointerInput(Unit) {
    var dragging: Int? = null
    var position = Offset.Zero
    detectDragGestures(
        onDragStart = { start ->
            position = start
            dragging = nearest(curve(), start, size.width.toFloat(), size.height.toFloat(), slop) ?: run {
                val added = point(start, size.width.toFloat(), size.height.toFloat())
                val next = curve().adding(added)
                updates.drag(next)
                next.points.indexOfFirst { abs(it.x - added.x) < ToneCurve.MINIMUM_GAP }.takeIf { it >= 0 }
            }
        },
        onDragEnd = {
            dragging = null
            updates.end()
        },
        onDragCancel = {
            dragging = null
            updates.end()
        },
        onDrag = { change, amount ->
            change.consume()
            position += amount
            val index = dragging ?: return@detectDragGestures
            val height = size.height.toFloat()
            val outside = position.y < -removeDistance || position.y > height + removeDistance
            if (outside && index != 0 && index != curve().points.lastIndex) {
                updates.drag(curve().removing(index))
                dragging = null
            } else {
                updates.drag(curve().moving(index, point(position, size.width.toFloat(), height)))
            }
        },
    )
}

/** The index of the curve's point within [slop] of [position] in a square of [width] × [height], or null. */
private fun nearest(curve: ToneCurve, position: Offset, width: Float, height: Float, slop: Float): Int? =
    curve.points.indices
        .map { it to hypot(curve.points[it].x * width - position.x, (1 - curve.points[it].y) * height - position.y) }
        .filter { it.second < slop }
        .minByOrNull { it.second }
        ?.first

private fun point(position: Offset, width: Float, height: Float) = CurvePoint(
    (position.x / max(width, 1f)).toDouble().coerceIn(0.0, 1.0),
    (1 - position.y / max(height, 1f)).toDouble().coerceIn(0.0, 1.0),
)

/**
 * The Color tool (as iOS `ColorMixerPanel`): the eight ranges as swatches (a dot on those changed), and hue,
 * saturation and luminance of the chosen one.
 */
@Composable
internal fun ColorPanel(mixer: ColorMixer, band: ColorBand, actions: EditorActions) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        ColorBand.entries.forEach { entry ->
            val name = stringResource(entry.title)
            val changed = stringResource(R.string.editor_band_changed)
            val swatch = Color.hsv(entry.hue.toFloat(), SWATCH_SATURATION, SWATCH_VALUE)
            val ring = if (entry == band) MaterialTheme.colorScheme.onSurface else Color.Transparent
            // A touch target of 48 dp around the swatch (SPEC §6.5); eight of them fit a phone's width.
            Box(
                Modifier
                    .size(SWATCH_TARGET)
                    .selectable(selected = entry == band, role = Role.Tab) {
                        actions.onChange { it.withColorBand(entry) }
                    }
                    .semantics {
                        contentDescription = name
                        if (!mixer[entry].isIdentity) stateDescription = changed
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(SWATCH_SIZE + 8.dp)
                        .border(2.dp, ring, CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(swatch),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    if (!mixer[entry].isIdentity) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
                    }
                }
            }
        }
    }
    val values = mixer[band]
    BandSlider(R.string.editor_hue, values.hue, actions.onDragEnd) { value ->
        actions.onDrag { it.withBand(it.edits.colorMixer[band].copy(hue = value)) }
    }
    BandSlider(R.string.editor_saturation, values.saturation, actions.onDragEnd) { value ->
        actions.onDrag { it.withBand(it.edits.colorMixer[band].copy(saturation = value)) }
    }
    BandSlider(R.string.editor_luminance, values.luminance, actions.onDragEnd) { value ->
        actions.onDrag { it.withBand(it.edits.colorMixer[band].copy(luminance = value)) }
    }
    TextButton(onClick = { actions.onChange { it.resetColors() } }, enabled = !mixer.isIdentity) {
        Text(stringResource(R.string.editor_reset_colors))
    }
}

@Composable
private fun BandSlider(title: Int, value: Double, onFinished: () -> Unit, onValue: (Double) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { onValue(it.toDouble()) },
            onValueChangeFinished = onFinished,
            valueRange = -1f..1f,
            modifier = Modifier.weight(1f).height(40.dp),
        )
        Text(
            formatDelta(value),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.widthIn(min = 40.dp).padding(start = 8.dp),
        )
    }
}

private val ColorBand.title: Int
    get() = when (this) {
        ColorBand.RED -> R.string.editor_band_red
        ColorBand.ORANGE -> R.string.editor_band_orange
        ColorBand.YELLOW -> R.string.editor_band_yellow
        ColorBand.GREEN -> R.string.editor_band_green
        ColorBand.AQUA -> R.string.editor_band_aqua
        ColorBand.BLUE -> R.string.editor_band_blue
        ColorBand.PURPLE -> R.string.editor_band_purple
        ColorBand.MAGENTA -> R.string.editor_band_magenta
    }
