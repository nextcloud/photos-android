/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.RetouchGeometry
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.editing.PictureObject
import com.nextcloud.photos.core.editing.RecipeRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The Erase tool's canvas, for tests. */
internal const val ERASE_CANVAS_TAG = "editor-erase-canvas"

/**
 * The editor's Erase tool (SPEC §7.16, as iOS `RemoveTool`): tap an object to erase it, or brush over it; people in
 * the background are offered for removal. Each removal is a stroke of the recipe ([PhotoEdits.retouch]), so Done,
 * Revert, saving into the file and the original work on it like on every other edit.
 */
internal object EraseTool {
    /** Brush sizes: half the brush's width as a fraction of the photo's shorter side (as iOS). */
    val BRUSH_SIZES = 0.01..0.08
    const val DEFAULT_BRUSH = 0.025

    /** Long edge of the picture objects are looked for on (as iOS). */
    const val PICK_PIXELS = 1024

    /** People under this share of the largest person are in the background (as iOS). */
    private const val BACKGROUND_SHARE = 4

    /** The largest person must cover this share of the picture to be a subject (as iOS). */
    private const val SUBJECT_SHARE = 0.02

    /** Points closer than this part of the brush add nothing but size to the recipe (as iOS). */
    private const val POINT_SPACING = 10

    /** The neighbourhood of a tap that picks an object, as a part of the picture's long edge. */
    private const val PICK_REACH = 256

    /**
     * The brushed [points] (fractions of the edited picture as shown) as a stroke on an original of [width] ×
     * [height]; null when none lies on it.
     */
    fun brush(points: List<Offset>, radius: Double, edits: PhotoEdits, width: Int, height: Int): RetouchStroke? {
        val mapped = points.mapNotNull {
            RetouchGeometry.originalPoint(it.x.toDouble(), it.y.toDouble(), edits, width, height)
        }
        if (mapped.isEmpty()) return null
        val kept = mutableListOf(mapped.first())
        val short = min(width, height).toDouble()
        for (point in mapped.drop(1)) {
            val last = kept.last()
            val distance = hypot((point.x - last.x) * width, (point.y - last.y) * height)
            if (distance >= radius * short / POINT_SPACING) kept += point
        }
        if (kept.size > 1 && kept.last() != mapped.last()) kept += mapped.last()
        return RetouchStroke.brush(radius, kept)
    }

    /** The object at [point] (fractions of the picture the [objects] were found on), as a stroke; null for none. */
    fun objectAt(objects: List<PictureObject>, point: RetouchPoint): RetouchStroke? {
        val first = objects.firstOrNull() ?: return null
        val x = (point.x * first.width).toInt()
        val y = (point.y * first.height).toInt()
        val reach = max(2, max(first.width, first.height) / PICK_REACH)
        val best = objects.map { it to it.coverage(x, y, reach) }.filter { it.second > 0 }.maxByOrNull { it.second }
        return best?.first?.let { RetouchStroke.areaOf(it.mask, it.width, it.height) }
    }

    /** People who are not the photo's subject, as strokes: much smaller than the largest person (as iOS). */
    fun backgroundPeople(objects: List<PictureObject>): List<RetouchStroke> {
        val people = objects.filter { it.person }
        return backgroundShares(people.map { it.share }).mapNotNull { index ->
            people[index].let { RetouchStroke.areaOf(it.mask, it.width, it.height) }
        }
    }

    /**
     * Which of the people (by their share of the picture) are in the background: those under a quarter of the
     * largest, when the largest is a real subject (at least 2 % of the picture). Indices in the order given.
     */
    fun backgroundShares(shares: List<Double>): List<Int> {
        val largest = shares.maxOrNull() ?: return emptyList()
        if (shares.size < 2 || largest < SUBJECT_SHARE) return emptyList()
        return shares.indices.filter { shares[it] > 0 && shares[it] < largest / BACKGROUND_SHARE }
    }

    /** [picture] at most [PICK_PIXELS] long. */
    fun small(picture: Bitmap): Bitmap {
        val factor = min(1f, PICK_PIXELS.toFloat() / max(picture.width, picture.height))
        if (factor >= 1f) return picture
        return picture.scale(
            max(1, (picture.width * factor).roundToInt()),
            max(1, (picture.height * factor).roundToInt()),
        )
    }
}

/**
 * The Erase tool's work off the main thread: filling a stroke in before it is added (so the picture never waits),
 * picking the object under a tap and finding people in the background, on [base] (the picture before any edit).
 */
internal class EraseController(
    private val scope: CoroutineScope,
    private val base: Bitmap,
    private val state: State<EditorUiState>,
    private val onChange: ((EditorUiState) -> EditorUiState) -> Unit,
) {
    private val objects: Deferred<List<PictureObject>> = scope.async(Dispatchers.Default, CoroutineStart.LAZY) {
        if (EditMasks.segmenter.picksObjects) EditMasks.segmenter.objects(EraseTool.small(base)) else emptyList()
    }

    /** Fills [strokes] in, then adds them (one change). */
    fun add(strokes: List<RetouchStroke>) {
        if (strokes.isEmpty() || state.value.erase.working) return
        onChange { it.erasing() }
        scope.launch { fill(strokes) }
    }

    /** A tap at [point] (fractions of the original): the object there, or a dot where nothing can be picked. */
    fun tap(point: RetouchPoint) {
        if (state.value.erase.working) return
        if (!EditMasks.segmenter.picksObjects) {
            add(listOf(RetouchStroke.brush(state.value.brushSize, listOf(point))))
            return
        }
        onChange { it.erasing() }
        scope.launch {
            val stroke = EraseTool.objectAt(objects.await(), point)
            if (stroke == null) onChange { it.nothingToPick() } else fill(listOf(stroke))
        }
    }

    /** Looks once for people in the background to offer. */
    fun findSuggestions() {
        if (state.value.erase.lookedForSuggestions || !EditMasks.segmenter.picksObjects) return
        onChange { it.withSuggestions(emptyList()) }
        scope.launch {
            val strokes = withContext(Dispatchers.Default) { EraseTool.backgroundPeople(objects.await()) }
            onChange { it.withSuggestions(strokes) }
        }
    }

    private suspend fun fill(strokes: List<RetouchStroke>) {
        val next = state.value.edits.retouch + strokes
        withContext(Dispatchers.Default) { RecipeRenderer.renderRetouch(base, PhotoEdits(retouch = next)) }
        onChange { it.erased(strokes) }
    }
}

@Composable
internal fun rememberEraseController(
    base: Bitmap?,
    state: EditorUiState,
    onChange: ((EditorUiState) -> EditorUiState) -> Unit,
): EraseController? {
    val scope = rememberCoroutineScope()
    val current = rememberUpdatedState(state)
    val change by rememberUpdatedState(onChange)
    return remember(base) { base?.let { EraseController(scope, it, current) { update -> change(update) } } }
}

/**
 * Over the editor's picture while the Erase tool is open: brushing draws the stroke in red, lifting fills it in; a tap
 * picks the object under it (a dot where objects cannot be picked).
 */
@Composable
internal fun EraseCanvas(
    state: EditorUiState,
    base: Bitmap,
    controller: EraseController,
    modifier: Modifier = Modifier,
) {
    val live = remember { mutableStateListOf<Offset>() }
    val edits by rememberUpdatedState(state.edits)
    val brushSize by rememberUpdatedState(state.brushSize)
    val working by rememberUpdatedState(state.erase.working)
    val description = stringResource(R.string.editor_edited_photo)
    val hint = stringResource(eraseHint())
    val suggestion = state.erase.suggestions.size.takeIf { it > 0 }?.let {
        pluralStringResource(R.plurals.editor_erase_background_people, it, it)
    }
    Box(
        modifier
            .testTag(ERASE_CANVAS_TAG)
            .semantics {
                contentDescription = description
                stateDescription = hint
                role = Role.Image
                if (suggestion != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(suggestion) {
                            controller.add(state.erase.suggestions)
                            true
                        },
                    )
                }
            }
            .eraseGestures(
                key = base,
                live = live,
                working = { working },
                onTap = { point ->
                    RetouchGeometry.originalPoint(
                        point.x.toDouble(),
                        point.y.toDouble(),
                        edits,
                        base.width,
                        base.height,
                    )
                        ?.let(controller::tap)
                },
                onBrush = { points ->
                    EraseTool.brush(points, brushSize, edits, base.width, base.height)?.let {
                        controller.add(listOf(it))
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (live.isEmpty()) return@Canvas
            val edited = EditGeometry.plan(base.width, base.height, edits).width
            val lineWidth = (brushSize * min(base.width, base.height) * 2 * size.width / edited).toFloat()
            val path = Path().apply {
                live.forEachIndexed { index, point ->
                    val x = point.x * size.width
                    val y = point.y * size.height
                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                }
                if (live.size == 1) lineTo(live[0].x * size.width, live[0].y * size.height)
            }
            drawPath(
                path,
                Color.Red.copy(alpha = STROKE_ALPHA),
                style = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        if (state.erase.working) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(32.dp))
            }
        }
    }
}

/**
 * A finger on the picture: its path in [live] (fractions of the picture) while it moves; lifted, a tap (it moved less
 * than the touch slop) or a brushed stroke.
 */
private fun Modifier.eraseGestures(
    key: Any,
    live: MutableList<Offset>,
    working: () -> Boolean,
    onTap: (Offset) -> Unit,
    onBrush: (List<Offset>) -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (working()) return@awaitEachGesture
        val width = size.width.toFloat()
        val height = size.height.toFloat()
        live.clear()
        live += Offset(down.position.x / width, down.position.y / height)
        var last = down.position
        var travel = 0f
        var change = down
        while (change.pressed) {
            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            travel = max(travel, (change.position - down.position).getDistance())
            last = change.position
            live += Offset(last.x / width, last.y / height)
            change.consume()
        }
        val points = live.toList()
        live.clear()
        if (travel < viewConfiguration.touchSlop) onTap(Offset(last.x / width, last.y / height)) else onBrush(points)
    }
}

/** Below the picture while the Erase tool is open: how it works, the brush size, suggestions and "Restore All". */
@Composable
internal fun ErasePanel(state: EditorUiState, controller: EraseController?, actions: EditorActions) {
    LaunchedEffect(controller) { controller?.findSuggestions() }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val nothing = state.erase.nothingToPick
        Text(
            stringResource(if (nothing) R.string.editor_erase_nothing_found else eraseHint()),
            style = MaterialTheme.typography.bodyMedium,
            color = if (nothing) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        val brushTitle = stringResource(R.string.editor_erase_brush_size)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(brushTitle, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(BRUSH_LABEL))
            Slider(
                value = state.brushSize.toFloat(),
                onValueChange = { value -> actions.onChange { it.withBrushSize(value.toDouble()) } },
                valueRange = EraseTool.BRUSH_SIZES.start.toFloat()..EraseTool.BRUSH_SIZES.endInclusive.toFloat(),
                modifier = Modifier.weight(1f).semantics { contentDescription = brushTitle },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val suggestions = state.erase.suggestions
            if (suggestions.isNotEmpty()) {
                OutlinedButton(onClick = { controller?.add(suggestions) }, enabled = !state.erase.working) {
                    Text(
                        pluralStringResource(
                            R.plurals.editor_erase_background_people,
                            suggestions.size,
                            suggestions.size,
                        ),
                    )
                }
            }
            if (state.edits.retouch.isNotEmpty()) {
                OutlinedButton(
                    onClick = { actions.onChange { it.restoreAll() } },
                    enabled = !state.erase.working,
                ) { Text(stringResource(R.string.editor_erase_restore_all)) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                stringResource(R.string.editor_erase_works_best),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** How to use the tool: tap or brush where objects can be picked, else brush. */
private fun eraseHint(): Int =
    if (EditMasks.segmenter.picksObjects) R.string.editor_erase_hint else R.string.editor_erase_hint_brush

private const val STROKE_ALPHA = 0.55f
private val BRUSH_LABEL = 96.dp
