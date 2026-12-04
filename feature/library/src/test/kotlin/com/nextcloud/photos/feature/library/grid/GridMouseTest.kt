/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.app.Activity
import android.content.ClipData
import android.net.Uri
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.feature.library.KeyboardTestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.util.Locale

/** Mouse and keyboard cursor in the grid's views (SPEC §6.6): Ctrl/Shift-click, right click, hover, cursor ring. */
@RunWith(AndroidJUnit4::class)
class GridMouseTest {
    private val opened = mutableListOf<Long>()
    private val menus = mutableListOf<Long>()
    private val drags = mutableListOf<List<Long>>()
    private var selection: Set<Long> = emptySet()
    private lateinit var layout: TimelineGridLayout

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val context = activity
        layout = TimelineGridLayout(
            context = context,
            colors = GridColors(0, 0, 0, 0),
            images = TileImageLoader.None,
            labels = HeaderLabels({ LocalDate.of(2026, 1, 1) }, Locale.UK, HeaderLabels.Words("Today", "Yesterday")),
            describe = { "Photo" },
            onOpen = { opened += it.entry.fileId },
            onColumnsChange = {},
            onSelectionChange = {
                selection = it
                layout.select(it)
            },
        )
        layout.pointer = GridPointer(
            onContextMenu = { photo, _, _ -> menus += photo.entry.fileId },
            onDragOut = { photos ->
                drags += photos.map { it.entry.fileId }
                ClipData.newRawUri("Photos", Uri.parse("content://test/1"))
            },
        )
        activity.setContentView(layout, ViewGroup.LayoutParams(WIDTH, HEIGHT))
        layout.show(KeyboardTestData.items, COLUMNS)
        idle()
    }

    private val recycler get() = layout.getChildAt(0) as RecyclerView

    private fun tile(fileId: Long): TileView = recycler.findViewHolderForItemId(fileId).itemView as TileView

    @Test
    fun aPlainClickOpensCtrlClickSelectsAndShiftClickSelectsTheRange() {
        click(1)
        assertEquals(listOf(1L), opened)
        click(2, KeyEvent.META_CTRL_ON)
        assertEquals(setOf(2L), selection)
        click(5, KeyEvent.META_SHIFT_ON)
        assertEquals(setOf(2L, 3L, 4L, 5L), selection)
        assertEquals(listOf(1L), opened)
    }

    @Test
    fun aRightClickOpensTheContextMenuInsteadOfThePhoto() {
        mouse(3, MotionEvent.BUTTON_SECONDARY)
        assertEquals(listOf(3L), menus)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun aMouseDragTakesTheSelectionOutOfTheApp() {
        click(2, KeyEvent.META_CTRL_ON)
        click(3, KeyEvent.META_CTRL_ON)
        val tile = tile(2)
        val x = tile.left + tile.width / 2f
        val y = tile.top + tile.height / 2f
        recycler.dispatchTouchEvent(mouseEvent(MotionEvent.ACTION_DOWN, x, y, MotionEvent.BUTTON_PRIMARY))
        recycler.dispatchTouchEvent(mouseEvent(MotionEvent.ACTION_MOVE, x + DRAG_PX, y, MotionEvent.BUTTON_PRIMARY))
        recycler.dispatchTouchEvent(mouseEvent(MotionEvent.ACTION_UP, x + DRAG_PX, y, 0))
        idle()
        assertEquals(listOf(listOf(2L, 3L)), drags)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun hoverShowsTheCheckWhichSelects() {
        val tile = tile(4)
        assertEquals(View.GONE, tile.check.visibility)
        tile.isHovered = true
        assertEquals(View.VISIBLE, tile.check.visibility)
        tile.check.performClick()
        assertEquals(setOf(4L), selection)
        tile.isHovered = false
        tile.resetHover()
        assertEquals(1f, tile.scaleX)
    }

    @Test
    fun theKeyboardCursorIsARing() {
        layout.showCursor(6)
        idle()
        assertTrue(tile(6).hasCursor)
        assertFalse(tile(5).hasCursor)
        layout.showCursor(null)
        idle()
        assertFalse(tile(6).hasCursor)
    }

    private fun click(fileId: Long, meta: Int = 0) {
        val tile = tile(fileId)
        val x = tile.left + tile.width / 2f
        val y = tile.top + tile.height / 2f
        recycler.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, meta))
        recycler.dispatchTouchEvent(MotionEvent.obtain(0, 1, MotionEvent.ACTION_UP, x, y, meta))
        idle()
    }

    private fun mouse(fileId: Long, button: Int) {
        val tile = tile(fileId)
        val x = tile.left + tile.width / 2f
        val y = tile.top + tile.height / 2f
        recycler.dispatchTouchEvent(mouseEvent(MotionEvent.ACTION_DOWN, x, y, button))
        recycler.dispatchTouchEvent(mouseEvent(MotionEvent.ACTION_UP, x, y, 0))
        idle()
    }

    private fun mouseEvent(action: Int, x: Float, y: Float, buttons: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
        }
        return MotionEvent.obtain(
            0, 0, action, 1, arrayOf(properties), arrayOf(coords), 0, buttons, 1f, 1f, 0, 0,
            InputDevice.SOURCE_MOUSE, 0,
        )
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        const val COLUMNS = 3
        const val WIDTH = 900
        const val HEIGHT = 2000
        const val DRAG_PX = 200f
    }
}
