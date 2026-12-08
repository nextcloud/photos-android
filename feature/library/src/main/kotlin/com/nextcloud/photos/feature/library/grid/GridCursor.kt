/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import com.nextcloud.photos.core.domain.timeline.GridItem

/** A move of the keyboard cursor in the grid (SPEC §6.6). Left and right are in reading order. */
enum class GridMove { BACK, FORWARD, UP, DOWN, FIRST, LAST }

/**
 * The keyboard cursor and range selection of the grid (SPEC §6.6), on the grid's items as laid out: a header is a row
 * of its own, photos fill [columns] per row after it.
 */
object GridCursor {
    /** Where the cursor on photo [from] goes; [from] itself when it cannot move, null when it is not in the grid. */
    fun move(items: List<GridItem>, columns: Int, from: Long, move: GridMove): Long? {
        val photos = layout(items, columns)
        val index = photos.indexOfFirst { it.fileId == from }
        if (index < 0) return null
        val current = photos[index]
        val target = when (move) {
            GridMove.BACK -> photos.getOrNull(index - 1)

            GridMove.FORWARD -> photos.getOrNull(index + 1)

            GridMove.FIRST -> photos.firstOrNull()

            GridMove.LAST -> photos.lastOrNull()

            GridMove.UP -> photos.subList(0, index).lastOrNull { it.row < current.row }?.let { above ->
                photos.subList(0, index).last { it.row == above.row && it.column <= current.column }
            }

            GridMove.DOWN -> photos.subList(index + 1, photos.size).firstOrNull { it.row > current.row }?.let { below ->
                photos.subList(index + 1, photos.size).filter { it.row == below.row }
                    .last { it.column <= current.column }
            }
        }
        return (target ?: current).fileId
    }

    /** The photo of the grid that shows [fileId]: itself, or the leader of the stack it is in (TL-6); null if none. */
    fun photoOf(items: List<GridItem>, fileId: Long): Long? = items.firstNotNullOfOrNull { item ->
        (item as? GridItem.Photo)?.entry?.takeIf { it.fileId == fileId || fileId in it.stackMembers }?.fileId
    }

    /** The photos from [a] to [b] (either order, both included) in the grid's order; empty when one is missing. */
    fun range(items: List<GridItem>, a: Long, b: Long): Set<Long> {
        val ids = items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId }
        val start = ids.indexOf(a)
        val end = ids.indexOf(b)
        if (start < 0 || end < 0) return emptySet()
        return ids.subList(minOf(start, end), maxOf(start, end) + 1).toSet()
    }

    private class Cell(val fileId: Long, val row: Int, val column: Int)

    private fun layout(items: List<GridItem>, columns: Int): List<Cell> {
        val cells = ArrayList<Cell>(items.size)
        var row = -1
        var column = columns
        items.forEach { item ->
            when (item) {
                is GridItem.Header -> {
                    row++
                    column = columns
                }

                is GridItem.Photo -> {
                    if (column >= columns) {
                        row++
                        column = 0
                    }
                    cells += Cell(item.entry.fileId, row, column)
                    column++
                }
            }
        }
        return cells
    }
}
