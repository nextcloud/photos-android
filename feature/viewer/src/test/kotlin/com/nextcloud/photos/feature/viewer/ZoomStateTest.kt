/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomStateTest {
    private fun state() = ZoomState().apply { size = IntSize(1000, 2000) }

    @Test
    fun doubleTapZoomsInAndOut() {
        val zoom = state()
        zoom.toggle(Offset(500f, 1000f))
        assertTrue(zoom.isZoomed)
        assertEquals(Offset.Zero, zoom.offset)
        zoom.toggle(Offset(500f, 1000f))
        assertFalse(zoom.isZoomed)
    }

    @Test
    fun scaleIsLimitedAndNeverBelowOne() {
        val zoom = state()
        zoom.transform(zoom = 100f, pan = Offset.Zero, centroid = Offset(500f, 1000f))
        assertEquals(8f, zoom.scale)
        zoom.transform(zoom = 0.001f, pan = Offset.Zero, centroid = Offset(500f, 1000f))
        assertEquals(1f, zoom.scale)
    }

    @Test
    fun panStaysInsideThePhoto() {
        val zoom = state()
        zoom.transform(zoom = 2f, pan = Offset(10_000f, -10_000f), centroid = Offset(500f, 1000f))
        // At 2x the photo can move by half its size in each direction.
        assertEquals(Offset(500f, -1000f), zoom.offset)
    }

    @Test
    fun aPinchInFromTheScreensSizeShrinksThePhotoCentredAndClosesBelowTheThreshold() {
        val zoom = state()
        zoom.transform(zoom = 0.9f, pan = Offset(300f, 300f), centroid = Offset(100f, 100f), canShrink = true)
        assertTrue(zoom.isShrunk)
        assertFalse("90 % springs back", zoom.closes)
        assertEquals(Offset.Zero, zoom.offset)
        zoom.transform(zoom = 0.8f, pan = Offset.Zero, centroid = Offset(500f, 1000f), canShrink = true)
        assertTrue("72 % closes the viewer", zoom.closes)
        zoom.transform(zoom = 0.01f, pan = Offset.Zero, centroid = Offset(500f, 1000f), canShrink = true)
        assertEquals(0.4f, zoom.scale)
    }
}
