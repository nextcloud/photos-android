/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.compare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The compare view's layout and shared zoom (as iOS `PhotographerToolsTests`). */
class CompareLayoutTest {
    @Test
    fun compareLayouts() {
        assertEquals(2 to 1, CompareLayout.grid(2, Extent(1200.0, 800.0)))
        assertEquals(1 to 2, CompareLayout.grid(2, Extent(600.0, 900.0)))
        assertEquals(2 to 2, CompareLayout.grid(3, Extent(1200.0, 800.0)))
        assertEquals(2 to 2, CompareLayout.grid(4, Extent(1200.0, 800.0)))
    }

    @Test
    fun actualPixelsZoom() {
        // A 6000 × 4000 photo in a 600 × 400 pane on a 2× screen: fit is 0.1 per pixel, 100 % is 0.5.
        val zoom = CompareLayout.actualPixelsZoom(Extent(6000.0, 4000.0), Extent(600.0, 400.0), density = 2.0)
        assertEquals(5.0, zoom, DELTA)
        // A small photo is never shown smaller than fitting.
        assertEquals(1.0, CompareLayout.actualPixelsZoom(Extent(100.0, 100.0), Extent(600.0, 400.0), 2.0), DELTA)
        assertEquals(6000.0, CompareLayout.pixelsNeeded(5.0, 0.1, Extent(6000.0, 4000.0), 2.0), DELTA)
    }

    @Test
    fun panStaysInsideThePicture() {
        val area = Extent(600.0, 400.0)
        // Not zoomed: always the middle.
        assertEquals(Fraction.CENTER, CompareLayout.clampedCenter(Fraction(0.9, 0.1), area, area))
        // Twice as large: the centre can go from 1/4 to 3/4.
        val shown = Extent(1200.0, 800.0)
        assertEquals(Fraction(0.75, 0.25), CompareLayout.clampedCenter(Fraction(0.9, 0.1), shown, area))
        assertEquals(Fraction(0.6, 0.4), CompareLayout.clampedCenter(Fraction(0.6, 0.4), shown, area))
    }

    @Test
    fun arrowsMoveTheFocusInTheGrid() {
        assertEquals(1, CompareLayout.move(0, 4, columns = 2, dx = 1, dy = 0))
        assertEquals(3, CompareLayout.move(1, 4, columns = 2, dx = 0, dy = 1))
        // Up from the top row and past the last photo stay.
        assertEquals(1, CompareLayout.move(1, 4, columns = 2, dx = 0, dy = -1))
        assertEquals(2, CompareLayout.move(2, 3, columns = 2, dx = 1, dy = 0))
        assertEquals(0, CompareLayout.move(0, 3, columns = 2, dx = -1, dy = 0))
    }

    @Test
    fun zoomStaysBetweenFitAndSixteenTimes() {
        assertEquals(CompareZoom.MAXIMUM, CompareZoom().zoomedTo(40.0).zoom, DELTA)
        val zoomed = CompareZoom(zoom = 3.0, center = Fraction(0.7, 0.3))
        // Back at fit the photos are centred again.
        assertEquals(CompareZoom(), zoomed.zoomedTo(0.5))
        assertFalse(CompareZoom().isZoomed)
    }

    private companion object {
        const val DELTA = 0.0001
    }
}
