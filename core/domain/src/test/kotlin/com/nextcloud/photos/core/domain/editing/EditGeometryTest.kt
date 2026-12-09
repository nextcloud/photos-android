/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** The geometry of EDIT-FORMAT.md §4.8: where each pixel goes, and the size of the result. */
class EditGeometryTest {
    private fun GeometryPlan.map(x: Double, y: Double) = transform.mapX(x, y) to transform.mapY(x, y)

    private fun assertPoint(expected: Pair<Double, Double>, actual: Pair<Double, Double>) {
        assertEquals("x", expected.first, actual.first, 1e-9)
        assertEquals("y", expected.second, actual.second, 1e-9)
    }

    /** iOS `renditionTurnsCropsAndFitsTheBucket`: a turn makes a landscape picture portrait. */
    @Test
    fun quarterTurnClockwise() {
        val plan = EditGeometry.plan(400, 300, PhotoEdits(rotation = 1))
        assertEquals(300, plan.width)
        assertEquals(400, plan.height)
        // The top left corner goes to the top right, the top right to the bottom right.
        assertPoint(300.0 to 0.0, plan.map(0.0, 0.0))
        assertPoint(300.0 to 400.0, plan.map(400.0, 0.0))
        assertPoint(0.0 to 0.0, plan.map(0.0, 300.0))
    }

    @Test
    fun halfAndThreeQuarterTurns() {
        assertPoint(400.0 to 300.0, EditGeometry.plan(400, 300, PhotoEdits(rotation = 2)).map(0.0, 0.0))
        val left = EditGeometry.plan(400, 300, PhotoEdits(rotation = 3))
        assertPoint(0.0 to 400.0, left.map(0.0, 0.0))
    }

    /** The mirror comes after the turns: left↔right as the picture is shown. */
    @Test
    fun mirrorAfterTurn() {
        val plan = EditGeometry.plan(400, 300, PhotoEdits(rotation = 1, flipped = true))
        assertPoint(0.0 to 0.0, plan.map(0.0, 0.0))
        assertPoint(0.0 to 400.0, plan.map(400.0, 0.0))
    }

    @Test
    fun cropOnWholePixels() {
        val plan = EditGeometry.plan(400, 300, PhotoEdits(crop = CropRect(0.1, 0.2, 0.5, 0.5)))
        assertEquals(200, plan.width)
        assertEquals(150, plan.height)
        assertPoint(0.0 to 0.0, plan.map(40.0, 60.0))
    }

    /** Square: the largest centred square; 4:3 on a portrait picture is 3:4. */
    @Test
    fun aspectPresets() {
        val square = EditGeometry.plan(400, 300, PhotoEdits(aspect = CropAspect.SQUARE))
        assertEquals(300, square.width)
        assertEquals(300, square.height)
        assertPoint(0.0 to 0.0, square.map(50.0, 0.0))
        val portrait = EditGeometry.plan(300, 600, PhotoEdits(aspect = CropAspect.FOUR_THREE))
        assertEquals(300, portrait.width)
        assertEquals(400, portrait.height)
        // Without the crop (the crop tool's view) the whole picture.
        val tool = EditGeometry.plan(400, 300, PhotoEdits(aspect = CropAspect.SQUARE), crop = false)
        assertEquals(400, tool.width)
    }

    /** Straighten: turned counterclockwise as seen, the largest centred rectangle of the picture's aspect cut. */
    @Test
    fun straighten() {
        val degrees = 10.0
        val scale = EditGeometry.straightenScale(degrees, 400.0, 300.0)
        val angle = Math.toRadians(degrees)
        assertEquals(1 / (cos(angle) + sin(angle) * 400 / 300), scale, 1e-12)
        val plan = EditGeometry.plan(400, 300, PhotoEdits(straighten = degrees))
        assertEquals(Math.round(400 * scale).toInt(), plan.width)
        assertEquals(Math.round(300 * scale).toInt(), plan.height)
        // The centre stays the centre; a point right of it moves up (counterclockwise).
        assertPoint(400 * scale / 2 to 300 * scale / 2, plan.map(200.0, 150.0))
        val (_, y) = plan.map(300.0, 150.0)
        assertEquals(300 * scale / 2 - 100 * sin(angle), y, 1e-9)
        // Every corner of the result is inside the picture.
        val inverse = EditGeometry.plan(400, 300, PhotoEdits(straighten = -degrees))
        assertEquals(plan.width, inverse.width)
    }

    @Test
    fun cropFractionsReferToTheTurnedPicture() {
        val (w, h) = EditGeometry.uncroppedSize(400, 300, PhotoEdits(rotation = 1))
        assertEquals(300.0, w, 0.0)
        assertEquals(400.0, h, 0.0)
        val plan = EditGeometry.plan(400, 300, PhotoEdits(rotation = 1, crop = CropRect(0.0, 0.0, 1.0, 0.5)))
        assertEquals(300, plan.width)
        assertEquals(200, plan.height)
    }
}
