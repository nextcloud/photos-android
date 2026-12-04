/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinchDetectorTest {
    private val begins = mutableListOf<Pair<Float, Float>>()
    private val factors = mutableListOf<Float>()
    private val detector = PinchDetector(
        minSpanPx = MIN_SPAN,
        listener = object : PinchDetector.Listener {
            override fun onPinchBegin(focusX: Float, focusY: Float) {
                begins += focusX to focusY
            }

            override fun onPinch(scaleFactor: Float, focusY: Float) {
                factors += scaleFactor
            }
        },
    )

    @Test
    fun fingersCloseTogetherStillPinch() {
        // 100 px apart, far below ScaleGestureDetector's minimum span of about 27 mm.
        down(500f)
        pointerDown(500f, 600f)
        move(500f, 600f)
        move(475f, 625f)
        move(450f, 650f)

        assertEquals(listOf(550f to CY), begins)
        assertEquals(listOf(1f, 1.5f, 200f / 150f), factors)
        assertTrue(detector.isInProgress)
    }

    @Test
    fun belowTheMinimumSpanNothingScales() {
        down(500f)
        pointerDown(500f, 505f)
        move(499f, 506f)
        move(450f, 650f)
        move(425f, 675f)

        assertTrue(detector.isInProgress)
        // Only the move between two spans above the minimum counts.
        assertEquals(listOf(250f / 200f), factors)
    }

    @Test
    fun liftingAFingerStartsANewBaselineAndTheGestureEndsWhenAllAreUp() {
        down(500f)
        pointerDown(500f, 600f)
        move(450f, 650f)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 450f, 650f)
        assertTrue(detector.isInProgress)
        send(MotionEvent.ACTION_UP, 450f)

        assertFalse(detector.isInProgress)
        assertEquals(listOf(2f), factors)
    }

    private fun down(x: Float) = send(MotionEvent.ACTION_DOWN, x)

    private fun pointerDown(x0: Float, x1: Float) =
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x0, x1)

    private fun move(x0: Float, x1: Float) = send(MotionEvent.ACTION_MOVE, x0, x1)

    private fun send(action: Int, vararg xs: Float) {
        val properties = Array(xs.size) { i -> MotionEvent.PointerProperties().apply { id = i } }
        val coords = Array(xs.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = xs[i]
                y = CY
            }
        }
        val event = MotionEvent.obtain(0, 0, action, xs.size, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        detector.onTouchEvent(event)
        event.recycle()
    }

    private companion object {
        const val MIN_SPAN = 40f
        const val CY = 1000f
    }
}
