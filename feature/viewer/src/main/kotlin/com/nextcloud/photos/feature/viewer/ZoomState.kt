/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Zoom and pan of one viewer page (VW-1). */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var size = IntSize.Zero

    val isZoomed: Boolean get() = scale > ZOOMED

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** Smaller than the screen: a pinch in that closes the viewer when released below [CLOSE_SCALE]. */
    val isShrunk: Boolean get() = scale < 1f

    /** Whether the photo was pinched small enough to close the viewer (SPEC §7.2, as iOS). */
    val closes: Boolean get() = scale < CLOSE_SCALE

    /**
     * @param canShrink a pinch may make the photo smaller than the screen, to close the viewer; otherwise the scale
     *   stops at 1
     */
    internal fun transform(zoom: Float, pan: Offset, centroid: Offset, canShrink: Boolean = false) {
        val newScale = (scale * zoom).coerceIn(if (canShrink) MIN_SHRINK else 1f, MAX_SCALE)
        if (newScale <= 1f) {
            // Shrinking: the photo stays centred.
            scale = newScale
            offset = Offset.Zero
            return
        }
        val center = Offset(size.width / 2f, size.height / 2f)
        // Keep the point under the fingers where it is.
        val newOffset = (offset + (centroid - center - offset) * (1 - newScale / scale)) + pan
        scale = newScale
        offset = clamp(newOffset)
    }

    /** Back to the screen's size after a pinch in that did not close the viewer. */
    internal suspend fun springBack() {
        animate(scale, 1f, animationSpec = tween(SPRING_BACK_MS)) { value, _ -> scale = value }
        offset = Offset.Zero
    }

    internal fun toggle(at: Offset) {
        if (isZoomed) {
            reset()
        } else {
            val center = Offset(size.width / 2f, size.height / 2f)
            scale = DOUBLE_TAP_SCALE
            offset = clamp((center - at) * (DOUBLE_TAP_SCALE - 1))
        }
    }

    private fun clamp(value: Offset): Offset {
        val maxX = size.width * (scale - 1) / 2
        val maxY = size.height * (scale - 1) / 2
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    private companion object {
        const val MAX_SCALE = 8f
        const val DOUBLE_TAP_SCALE = 2.5f
        const val ZOOMED = 1.01f
        const val MIN_SHRINK = 0.4f
        const val CLOSE_SCALE = 0.8f
        const val SPRING_BACK_MS = 200
    }
}

/**
 * Pinch, pan and double-tap zoom; [onHold] is told when a long press starts and ends. While not zoomed, single-finger
 * drags are left to the pager (and swipe down to close); while zoomed, they pan the photo.
 */
fun Modifier.zoomable(
    state: ZoomState,
    onTap: () -> Unit,
    onHold: ((Boolean) -> Unit)? = null,
    onPinchClose: (() -> Unit)? = null,
): Modifier = this
    .pointerInput(state, onHold != null) {
        detectTapGestures(
            onTap = { onTap() },
            onDoubleTap = { state.toggle(it) },
            // With a Live Photo a long press is the hold below, not also a tap when released.
            onLongPress = onHold?.let { { _: Offset -> } },
            onPress = {
                // Holding a Live Photo or motion photo plays its motion until released (SPEC §5.4).
                val hold = onHold ?: return@detectTapGestures
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { tryAwaitRelease() }
                if (released == null && !state.isZoomed) {
                    hold(true)
                    tryAwaitRelease()
                    hold(false)
                }
            },
        )
    }
    .pointerInput(state, onPinchClose != null) {
        // The gesture scope cannot animate after the fingers are up; this scope can.
        coroutineScope {
            val scope = this
            awaitEachGesture { pinchAndPan(state, onPinchClose, scope) }
        }
    }
    .graphicsLayer {
        state.size = IntSize(size.width.toInt(), size.height.toInt())
        scaleX = state.scale
        scaleY = state.scale
        translationX = state.offset.x
        translationY = state.offset.y
    }

/** One gesture: two fingers zoom, one pans a zoomed photo; a pinch in from the screen's size may close the viewer. */
private suspend fun AwaitPointerEventScope.pinchAndPan(
    state: ZoomState,
    onPinchClose: (() -> Unit)?,
    scope: CoroutineScope,
) {
    awaitFirstDown(requireUnconsumed = false)
    // Pinching in from the screen's size closes the viewer (not when zoomed in first: that zooms out).
    val canShrink = onPinchClose != null && !state.isZoomed
    do {
        val event = awaitPointerEvent()
        follow(event, state, canShrink)
    } while (event.changes.any { it.pressed })
    when {
        !state.isShrunk -> Unit
        state.closes && onPinchClose != null -> onPinchClose()
        else -> scope.launch { state.springBack() }
    }
}

/** Two fingers zoom; one finger pans a zoomed photo (otherwise it is left to the pager and swipe down). */
private fun follow(event: PointerEvent, state: ZoomState, canShrink: Boolean) {
    val fingers = event.changes.count { it.pressed }
    if (fingers < 2 && !state.isZoomed) return
    state.transform(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(), canShrink)
    event.changes.forEach { if (it.positionChanged()) it.consume() }
}
