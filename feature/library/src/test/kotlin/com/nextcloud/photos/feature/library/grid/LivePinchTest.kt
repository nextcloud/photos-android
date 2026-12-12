/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.feature.library.KeyboardTestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.util.Locale

/**
 * The live pinch between the grid's column counts (SPEC §6.4, as iOS and Google Photos): the grid follows the fingers
 * around them; a column step brings in the new layout at the size the tiles had, and the grid settles when the
 * fingers lift.
 */
@RunWith(AndroidJUnit4::class)
class LivePinchTest {
    private val steps = mutableListOf<Int>()
    private lateinit var layout: TimelineGridLayout
    private var down = 0L

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        layout = TimelineGridLayout(
            context = activity,
            colors = GridColors(0, 0, 0, 0),
            images = TileImageLoader.None,
            labels = HeaderLabels({ LocalDate.of(2026, 1, 1) }, Locale.UK, HeaderLabels.Words("Today", "Yesterday")),
            describe = { "Photo" },
            onOpen = {},
            onColumnsChange = { columns ->
                steps += columns
                layout.show(KeyboardTestData.items, columns)
            },
            onSelectionChange = {},
        )
        activity.setContentView(layout, ViewGroup.LayoutParams(WIDTH, HEIGHT))
        layout.show(KeyboardTestData.items, COLUMNS)
        idle()
    }

    private val recycler get() = layout.getChildAt(0) as RecyclerView

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Two fingers around the middle, [span] pixels apart. */
    private fun event(action: Int, span: Float): MotionEvent {
        val properties = Array(2) { MotionEvent.PointerProperties().apply { id = it } }
        val coords = Array(2) { index ->
            MotionEvent.PointerCoords().apply {
                x = WIDTH / 2f + (if (index == 0) -span / 2 else span / 2)
                y = HEIGHT / 2f
            }
        }
        val count = if (action == MotionEvent.ACTION_DOWN) 1 else 2
        val now = SystemClock.uptimeMillis()
        return MotionEvent.obtain(down, now, action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private fun pinch(vararg spans: Float) {
        down = SystemClock.uptimeMillis()
        recycler.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, spans.first()))
        recycler.dispatchTouchEvent(event(SECOND_DOWN, spans.first()))
        for (span in spans) {
            SystemClock.sleep(STEP_MS)
            recycler.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, span))
            idle()
        }
    }

    private fun lift() {
        recycler.dispatchTouchEvent(event(SECOND_UP, 0f))
        recycler.dispatchTouchEvent(event(MotionEvent.ACTION_UP, 0f))
        idle()
    }

    @Test
    fun theGridFollowsTheFingersAndSettles() {
        pinch(START, START * SMALL)
        assertEquals(SMALL, recycler.scaleX, TOLERANCE)
        assertEquals(WIDTH / 2f, recycler.pivotX, TOLERANCE)
        assertTrue("no step yet", steps.isEmpty())
        lift()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertEquals(1f, recycler.scaleX, TOLERANCE)
    }

    @Test
    fun aStepBringsTheNewColumnsInAtTheSizeTheTilesHad() {
        pinch(START, START * SMALL, START * BIG)
        assertEquals(listOf(COLUMNS - 1), steps)
        // Grown by 1.3 with the fingers, then the new layout (5 → 4 columns) comes in at 4/5 of that.
        assertEquals(BIG * (COLUMNS - 1) / COLUMNS, recycler.scaleX, TOLERANCE)
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1920
        const val COLUMNS = 5
        const val START = 300f
        const val SMALL = 1.1f
        const val BIG = 1.3f
        const val STEP_MS = 16L
        const val TOLERANCE = 0.01f
        const val SECOND_DOWN = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        const val SECOND_UP = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    }
}
