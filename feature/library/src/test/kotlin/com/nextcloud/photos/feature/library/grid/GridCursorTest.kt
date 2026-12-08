/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.feature.library.KeyboardTestData
import com.nextcloud.photos.feature.library.LibraryKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The keyboard cursor in the grid (SPEC §6.6); header, [1 2 3], [4 5], header, [6 7] in three columns. */
class GridCursorTest {
    private val items = KeyboardTestData.items

    private fun move(from: Long, move: GridMove) = GridCursor.move(items, COLUMNS, from, move)

    @Test
    fun theTestDataIsLaidOutAsExpected() {
        assertEquals(
            listOf(null, 1L, 2L, 3L, 4L, 5L, null, 6L, 7L),
            items.map {
                (it as? GridItem.Photo)?.entry?.fileId
            },
        )
    }

    @Test
    fun leftAndRightGoInReadingOrderAcrossRowsAndDays() {
        assertEquals(4L, move(3, GridMove.FORWARD))
        assertEquals(6L, move(5, GridMove.FORWARD))
        assertEquals(5L, move(6, GridMove.BACK))
        assertEquals(1L, move(1, GridMove.BACK))
        assertEquals(7L, move(7, GridMove.FORWARD))
    }

    @Test
    fun upAndDownKeepTheColumnOrGoToTheLastPhotoOfAShorterRow() {
        assertEquals(4L, move(1, GridMove.DOWN))
        assertEquals(5L, move(3, GridMove.DOWN))
        assertEquals(7L, move(5, GridMove.DOWN))
        assertEquals(6L, move(4, GridMove.DOWN))
        assertEquals(7L, move(7, GridMove.DOWN))
        assertEquals(5L, move(7, GridMove.UP))
        assertEquals(2L, move(5, GridMove.UP))
        assertEquals(2L, move(2, GridMove.UP))
    }

    @Test
    fun homeAndEnd() {
        assertEquals(1L, move(5, GridMove.FIRST))
        assertEquals(7L, move(2, GridMove.LAST))
    }

    @Test
    fun aPhotoNoLongerInTheGridHasNoMove() = assertNull(move(42, GridMove.DOWN))

    @Test
    fun showInFolderFindsThePhotoOrTheStackItIsIn() {
        assertEquals(5L, GridCursor.photoOf(items, 5))
        assertNull(GridCursor.photoOf(items, 42))
        val stacked = items.map { item ->
            if (item is GridItem.Photo && item.entry.fileId == 6L) {
                GridItem.Photo(item.entry.copy(stackMembers = listOf(60L, 61L)), item.section)
            } else {
                item
            }
        }
        assertEquals(6L, GridCursor.photoOf(stacked, 61))
    }

    @Test
    fun rangesAreInGridOrderEitherWay() {
        assertEquals(setOf(4L, 5L, 6L), GridCursor.range(items, 6, 4))
        assertEquals(setOf(2L), GridCursor.range(items, 2, 2))
        assertEquals(emptySet<Long>(), GridCursor.range(items, 2, 42))
    }

    @Test
    fun leftAndRightSwapInRightToLeftLayouts() {
        assertEquals(GridMove.BACK, LibraryKey.LEFT.move(rtl = false))
        assertEquals(GridMove.FORWARD, LibraryKey.LEFT.move(rtl = true))
        assertEquals(GridMove.BACK, LibraryKey.RIGHT.move(rtl = true))
        assertNull(LibraryKey.DELETE.move(rtl = false))
    }

    private companion object {
        const val COLUMNS = 3
    }
}
