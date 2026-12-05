/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.photos.core.domain.timeline.GridItem
import kotlin.math.hypot

/**
 * Mouse buttons in the grid (SPEC §6.6): a right click opens the context menu, a drag with the primary button takes
 * the photo (or the selection it is part of) out of the app. Remembers the modifiers of the last press for clicks.
 */
internal class GridMouse(
    private val recycler: RecyclerView,
    private val adapter: TimelineAdapter,
    private val pointer: () -> GridPointer,
) {
    /** Meta state (Ctrl, Shift) of the last press. */
    var downMeta = 0
        private set

    /** The gesture belongs to a right click or a drag out; the grid ignores the rest of it. */
    var taken = false
        private set

    private var mouseDown: MotionEvent? = null
    private val touchSlop = ViewConfiguration.get(recycler.context).scaledTouchSlop

    /** Returns whether the gesture is taken over. */
    fun onTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)

            MotionEvent.ACTION_MOVE -> {
                val down = mouseDown
                if (down != null && hypot(e.x - down.x, e.y - down.y) > touchSlop) {
                    mouseDown = null
                    taken = dragOut(down.x, down.y)
                    down.recycle()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                forgetDown()
                val wasTaken = taken
                taken = false
                return wasTaken
            }
        }
        return taken
    }

    private fun down(e: MotionEvent) {
        downMeta = e.metaState
        taken = false
        forgetDown()
        val photo = photoUnder(e.x, e.y) ?: return
        if (e.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) {
            pointer().onContextMenu(photo, e.x + recycler.left, e.y + recycler.top)
            taken = true
        } else if (e.isFromSource(InputDevice.SOURCE_MOUSE)) {
            mouseDown = MotionEvent.obtain(e)
        }
    }

    private fun forgetDown() {
        mouseDown?.recycle()
        mouseDown = null
    }

    private fun photoUnder(x: Float, y: Float): GridItem.Photo? {
        val child = recycler.findChildViewUnder(x, y) ?: return null
        return adapter.currentList.getOrNull(recycler.getChildAdapterPosition(child)) as? GridItem.Photo
    }

    /** Starts a drag of the photo at [x], [y] (with the rest of the selection when it is selected) to other apps. */
    private fun dragOut(x: Float, y: Float): Boolean {
        val child = recycler.findChildViewUnder(x, y) ?: return false
        val photo = photoUnder(x, y) ?: return false
        val photos = if (photo.entry.fileId in adapter.selection) {
            adapter.currentList.filterIsInstance<GridItem.Photo>().filter { it.entry.fileId in adapter.selection }
        } else {
            listOf(photo)
        }
        val clip = pointer().onDragOut(photos) ?: return false
        return child.startDragAndDrop(
            clip,
            View.DragShadowBuilder(child),
            // Tells this window's drop targets that the drag is from here (an album takes drags from other windows).
            photos,
            View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ,
        )
    }
}
