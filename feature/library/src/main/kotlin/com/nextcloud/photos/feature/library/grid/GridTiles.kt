/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.photos.core.domain.timeline.GridItem

/** The grid's tiles as the viewer's transition needs them (SPEC §6.2): where they are, scrolled on screen, hidden. */
class GridTiles internal constructor(
    private val recycler: RecyclerView,
    private val layoutManager: GridLayoutManager,
    private val adapter: TimelineAdapter,
) {
    /** The window bounds of the tile of [fileId] (or of its stack) when it is at least partly on screen. */
    fun bounds(fileId: Long): Rect? {
        val position = positionOf(fileId)
        if (position < 0 || !recycler.isAttachedToWindow) return null
        val view = layoutManager.findViewByPosition(position) ?: return null
        val grid = recycler.windowRect()
        val visible = Rect(grid.left, grid.top, grid.right, grid.bottom - recycler.paddingBottom)
        return view.windowRect().takeIf { it.overlaps(visible) }
    }

    /**
     * The window bounds of the photo tiles on screen, by the file id of their photo (SPEC §6.4, the zoom morph). Only
     * the attached tiles are looked at, never the whole list.
     */
    fun visibleBounds(): Map<Long, Rect> {
        if (!recycler.isAttachedToWindow) return emptyMap()
        val grid = recycler.windowRect()
        val visible = Rect(grid.left, grid.top, grid.right, grid.bottom - recycler.paddingBottom)
        val list = adapter.currentList
        val result = HashMap<Long, Rect>()
        for (index in 0 until recycler.childCount) {
            val child = recycler.getChildAt(index)
            val photo = list.getOrNull(recycler.getChildAdapterPosition(child)) as? GridItem.Photo ?: continue
            val bounds = child.windowRect()
            if (bounds.overlaps(visible)) result[photo.entry.fileId] = bounds
        }
        return result
    }

    /** Scrolls the tile of [fileId] on screen when it is not (the viewer paged to another photo). */
    fun reveal(fileId: Long) {
        val position = positionOf(fileId)
        if (position < 0) return
        val first = layoutManager.findFirstCompletelyVisibleItemPosition()
        val last = layoutManager.findLastCompletelyVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION || position < first || position > last) {
            layoutManager.scrollToPositionWithOffset(position, recycler.height / REVEAL_HEIGHT_DIVISOR)
        }
    }

    /** Hides the tile of [fileId] (or of its stack); null shows all. */
    fun hide(fileId: Long?) {
        val photo = fileId?.let { adapter.currentList.getOrNull(positionOf(it)) as? GridItem.Photo }
        adapter.updateHidden(photo?.entry?.fileId)
    }

    private fun positionOf(fileId: Long): Int = adapter.currentList.indexOfFirst {
        it is GridItem.Photo && (it.entry.fileId == fileId || fileId in it.entry.stackMembers)
    }

    private fun View.windowRect(): Rect {
        val location = IntArray(2).also(::getLocationInWindow)
        return Rect(
            location[0].toFloat(),
            location[1].toFloat(),
            (location[0] + width).toFloat(),
            (location[1] + height).toFloat(),
        )
    }

    private companion object {
        /** A revealed tile lands a third down, as after a zoom. */
        const val REVEAL_HEIGHT_DIVISOR = 3
    }
}
