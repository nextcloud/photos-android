/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Turns, mirror and crop as the user sees them (as iOS `PhotoEdits` and `CropRect`). */
class PhotoEditsTest {
    private fun assertRect(expected: CropRect, actual: CropRect?) {
        val rect = actual!!
        assertEquals("x", expected.x, rect.x, 1e-12)
        assertEquals("y", expected.y, rect.y, 1e-12)
        assertEquals("width", expected.width, rect.width, 1e-12)
        assertEquals("height", expected.height, rect.height, 1e-12)
    }

    @Test
    fun turnsCarryTheCrop() {
        val crop = CropRect(0.1, 0.2, 0.3, 0.4)
        val turned = PhotoEdits(crop = crop).rotated(clockwise = true)
        assertEquals(1, turned.rotation)
        assertRect(CropRect(0.4, 0.1, 0.4, 0.3), turned.crop)
        val back = turned.rotated(clockwise = false)
        assertEquals(0, back.rotation)
        assertEquals(crop.x, back.crop!!.x, 1e-12)
        assertEquals(crop.y, back.crop!!.y, 1e-12)
    }

    /** On a mirrored picture a turn to the right is a turn to the left underneath (the mirror comes after). */
    @Test
    fun turnsOfAMirroredPicture() {
        val mirrored = PhotoEdits().flipped()
        assertEquals(3, mirrored.rotated(clockwise = true).rotation)
        assertEquals(1, mirrored.rotated(clockwise = false).rotation)
        assertEquals(0, PhotoEdits().rotated(false).rotated(false).rotated(false).rotated(false).rotation)
    }

    @Test
    fun flipMirrorsTheCrop() {
        val flipped = PhotoEdits(crop = CropRect(0.1, 0.2, 0.3, 0.4)).flipped()
        assertTrue(flipped.flipped)
        assertEquals(0.6, flipped.crop!!.x, 1e-12)
    }

    @Test
    fun adjustmentsAreClampedAndNeutralRemoved() {
        val edits = PhotoEdits().with(Adjustment.EXPOSURE, 5.0)
        assertEquals(2.0, edits[Adjustment.EXPOSURE], 0.0)
        assertTrue(edits.with(Adjustment.EXPOSURE, 0.0).isIdentity)
        assertFalse(edits.isIdentity)
    }

    @Test
    fun normalizedIgnoresWhatChangesNothing() {
        assertTrue(PhotoEdits(aspectLocked = true, crop = CropRect.FULL, aspect = CropAspect.FREE).isIdentity)
        assertFalse(PhotoEdits(aspect = CropAspect.SQUARE).isIdentity)
        assertTrue(PhotoEdits(rotation = 1).changesGeometry)
        assertFalse(PhotoEdits().with(Adjustment.TINT, 0.2).changesGeometry)
    }

    @Test
    fun aspectsFollowThePicturesOrientation() {
        assertEquals(4.0 / 3, CropAspect.FOUR_THREE.pixelAspect(400.0, 300.0)!!, 1e-12)
        assertEquals(3.0 / 4, CropAspect.FOUR_THREE.pixelAspect(300.0, 400.0)!!, 1e-12)
        assertEquals(2.0, CropAspect.ORIGINAL.pixelAspect(200.0, 100.0)!!, 0.0)
        assertEquals(null, CropAspect.FREE.pixelAspect(200.0, 100.0))
    }

    /** iOS `CropRect.dragged`: never off the picture, never smaller than the minimum. */
    @Test
    fun draggingHandles() {
        val rect = CropRect(0.2, 0.2, 0.6, 0.6)
        assertRect(CropRect(0.0, 0.2, 0.8, 0.6), rect.dragged(CropRect.Handle.LEFT, -0.5, 0.0))
        val tiny = rect.dragged(CropRect.Handle.RIGHT, -1.0, 0.0)
        assertEquals(CropRect.MINIMUM_SIDE, tiny.width, 1e-12)
        val moved = rect.dragged(CropRect.Handle.MOVE, 1.0, -1.0)
        assertEquals(0.4, moved.x, 1e-12)
        assertEquals(0.0, moved.y, 1e-12)
        // A square stays square on a 2:1 picture (pixel aspect 1).
        val locked = CropRect(0.25, 0.0, 0.5, 1.0)
            .dragged(
                CropRect.Handle.BOTTOM_RIGHT,
                -0.1,
                -0.1,
                lockedAspect = 1.0,
                pictureWidth = 200.0,
                pictureHeight = 100.0,
            )
        assertEquals(1.0, locked.pixelAspect(200.0, 100.0), 1e-9)
        assertEquals(0.25, locked.x, 1e-12)
        assertEquals(0.0, locked.y, 1e-12)
    }

    @Test
    fun centeredArea() {
        assertEquals(CropRect(0.25, 0.0, 0.5, 1.0), CropRect.centered(1.0, 200.0, 100.0))
        assertEquals(CropRect(0.0, 0.25, 1.0, 0.5), CropRect.centered(2.0, 100.0, 100.0))
    }
}
