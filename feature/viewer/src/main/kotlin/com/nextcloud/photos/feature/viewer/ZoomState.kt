/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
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

    internal fun transform(zoom: Float, pan: Offset, centroid: Offset) {
        val newScale = (scale * zoom).coerceIn(1f, MAX_SCALE)
        val center = Offset(size.width / 2f, size.height / 2f)
        // Keep the point under the fingers where it is.
        val newOffset = (offset + (centroid - center - offset) * (1 - newScale / scale)) + pan
        scale = newScale
        offset = clamp(newOffset)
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
    }
}

/**
 * Pinch, pan and double-tap zoom; [onHold] is told when a long press starts and ends. While not zoomed, single-finger
 * drags are left to the pager (and swipe down to close); while zoomed, they pan the photo.
 */
fun Modifier.zoomable(state: ZoomState, onTap: () -> Unit, onHold: ((Boolean) -> Unit)? = null): Modifier = this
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
    .pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers >= 2 || state.isZoomed) {
                    state.transform(event.calculateZoom(), event.calculatePan(), event.calculateCentroid())
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
    .graphicsLayer {
        state.size = IntSize(size.width.toInt(), size.height.toInt())
        scaleX = state.scale
        scaleY = state.scale
        translationX = state.offset.x
        translationY = state.offset.y
    }
