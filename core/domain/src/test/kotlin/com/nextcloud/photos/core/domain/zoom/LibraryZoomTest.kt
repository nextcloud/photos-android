/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.domain.zoom.LibraryZoomStop.Days
import com.nextcloud.photos.core.domain.zoom.LibraryZoomStop.Grid
import com.nextcloud.photos.core.domain.zoom.LibraryZoomStop.Months
import com.nextcloud.photos.core.domain.zoom.LibraryZoomStop.Years
import com.nextcloud.photos.core.model.LibraryZoomLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryZoomTest {
    private val ladder = LibraryZoomLadder(3..9, defaultColumns = 4)

    @Test
    fun ladderOrder() {
        assertEquals(
            listOf(Years, Months, Days, Grid(9), Grid(8), Grid(7), Grid(6), Grid(5), Grid(4), Grid(3)),
            ladder.stops,
        )
        assertEquals(Grid(9), ladder.densestGrid)
        assertEquals(Grid(4), LibraryZoomStop.of(LibraryZoomLevel.ALL, 4))
        assertEquals(Months, LibraryZoomStop.of(LibraryZoomLevel.MONTHS, 4))
    }

    @Test
    fun moving() {
        assertEquals(Months, ladder.moved(Years, 1))
        assertEquals(Years, ladder.moved(Months, -3))
        assertEquals(Days, ladder.moved(Grid(9), -1))
        assertEquals(Grid(3), ladder.moved(Grid(4), 5))
        // A column count off the ladder counts as the closest one.
        assertEquals(ladder.indexOf(Grid(3)), ladder.indexOf(Grid(1)))
        assertFalse(ladder.canZoomOut(Years))
        assertFalse(ladder.canZoomIn(Grid(3)))
        assertTrue(ladder.canZoomIn(Days))
    }

    @Test
    fun pinchInOnDaysReturnsToThePreviousStep() {
        assertEquals(Grid(6), ladder.target(Days, 1, previousColumns = 6))
        assertEquals(Grid(3), ladder.target(Days, 2, previousColumns = 3))
        // The densest step was before: the default step.
        assertEquals(Grid(4), ladder.target(Days, 1, previousColumns = 9))
        assertEquals(Grid(5), ladder.target(Months, 3, previousColumns = 5))
        assertEquals(Days, ladder.target(Months, 1, previousColumns = 5))
        assertEquals(Days, ladder.target(Grid(9), -1, previousColumns = 9))
    }

    @Test
    fun gestureSteps() {
        assertEquals(0, LibraryZoomGesture.steps(1.1))
        assertEquals(0, LibraryZoomGesture.steps(1 / 1.1))
        assertEquals(1, LibraryZoomGesture.steps(1.3))
        assertEquals(-1, LibraryZoomGesture.steps(1 / 1.3))
        assertEquals(2, LibraryZoomGesture.steps(1.22 * 3.1))
        assertEquals(3, LibraryZoomGesture.steps(1000.0))
        assertEquals(0, LibraryZoomGesture.steps(Double.NaN))
    }

    @Test
    fun displayScaleResistsAtTheEnds() {
        assertEquals(1.5, LibraryZoomGesture.displayScale(1.5, canZoomIn = true, canZoomOut = true), 1e-9)
        assertEquals(2.5, LibraryZoomGesture.displayScale(10.0, canZoomIn = true, canZoomOut = true), 1e-9)
        val resisted = LibraryZoomGesture.displayScale(0.5, canZoomIn = true, canZoomOut = false)
        assertTrue(resisted < 1 && resisted >= 1 / 1.08)
        assertEquals(1.0, LibraryZoomGesture.displayScale(0.0, canZoomIn = true, canZoomOut = true), 0.0)
    }
}
