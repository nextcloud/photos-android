/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.MotionEvent
import kotlin.math.hypot

/**
 * Two-finger pinch for the grid. Unlike [android.view.ScaleGestureDetector], which ignores fingers closer than about
 * 27 mm, it reacts from [minSpanPx] on, like the pinch on the zoom level cards. Once two fingers are down the gesture
 * is a pinch until all fingers are up.
 */
internal class PinchDetector(private val minSpanPx: Float, private val listener: Listener) {

    interface Listener {
        /** Two fingers are down, centred at ([focusX], [focusY]). */
        fun onPinchBegin(focusX: Float, focusY: Float)

        /** The span changed by [scaleFactor] (> 1 apart, < 1 together) since the last call. */
        fun onPinch(scaleFactor: Float, focusY: Float)
    }

    var isInProgress = false
        private set

    /** The span of the last event, or 0 when the next one only sets the baseline. */
    private var lastSpan = 0f

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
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
        if (fingers.size < 2) return
        val focusX = fingers.map { event.getX(it) }.average().toFloat()
        val focusY = fingers.map { event.getY(it) }.average().toFloat()
        val span = 2 * fingers.map { hypot(event.getX(it) - focusX, event.getY(it) - focusY) }.average().toFloat()
        if (!isInProgress) {
            isInProgress = true
            listener.onPinchBegin(focusX, focusY)
        }
        if (span < minSpanPx) {
            lastSpan = 0f
            return
        }
        if (lastSpan > 0f && event.actionMasked == MotionEvent.ACTION_MOVE) listener.onPinch(span / lastSpan, focusY)
        lastSpan = span
    }
}
