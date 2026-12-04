/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.MotionEvent
import com.nextcloud.photos.core.domain.zoom.PinchVelocity
import kotlin.math.hypot

/**
 * Two-finger pinch for the grid. Unlike [android.view.ScaleGestureDetector], which ignores fingers closer than about
 * 27 mm, it reacts from [minSpanPx] on, like the pinch on the zoom level cards. Once two fingers are down the gesture
 * is a pinch until all fingers are up. It tracks the pinch's speed for its momentum (as iOS `projectedScale`).
 */
internal class PinchDetector(private val minSpanPx: Float, private val listener: Listener) {

    interface Listener {
        /** Two fingers are down, centred at ([focusX], [focusY]). */
        fun onPinchBegin(focusX: Float, focusY: Float)

        /** The span changed by [scaleFactor] (> 1 apart, < 1 together) since the last call. */
        fun onPinch(scaleFactor: Float, focusY: Float)

        /**
         * Fewer than two fingers are left: the pinch, now at [scale] since it began, was changing by [velocity] (scale
         * per second) when they lifted.
         */
        fun onPinchEnd(scale: Float, velocity: Double) = Unit
    }

    var isInProgress = false
        private set

    /** The span of the last event, or 0 when the next one only sets the baseline. */
    private var lastSpan = 0f

    /** The pinch's scale since it began, and its speed. */
    private var scale = 1f
    private val velocity = PinchVelocity()
    private var ended = false

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) end(event)
                isInProgress = false
                lastSpan = 0f
                return
            }

            // A finger more or less moves the centroid and the span: start a new baseline.
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> lastSpan = 0f

            else -> Unit
        }
        val lifted = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        val fingers = (0 until event.pointerCount).filter { it != lifted }
        if (fingers.size < 2) {
            end(event)
            return
        }
        val focusX = fingers.map { event.getX(it) }.average().toFloat()
        val focusY = fingers.map { event.getY(it) }.average().toFloat()
        val span = 2 * fingers.map { hypot(event.getX(it) - focusX, event.getY(it) - focusY) }.average().toFloat()
        if (!isInProgress) {
            isInProgress = true
            ended = false
            scale = 1f
            velocity.reset()
            listener.onPinchBegin(focusX, focusY)
        }
        if (span < minSpanPx) {
            lastSpan = 0f
            return
        }
        if (lastSpan > 0f && event.actionMasked == MotionEvent.ACTION_MOVE) {
            scale *= span / lastSpan
            velocity.add(event.eventTime, scale.toDouble())
            listener.onPinch(span / lastSpan, focusY)
        }
        lastSpan = span
    }

    private fun end(event: MotionEvent) {
        if (!isInProgress || ended) return
        ended = true
        listener.onPinchEnd(scale, velocity.velocity(event.eventTime))
    }
}
