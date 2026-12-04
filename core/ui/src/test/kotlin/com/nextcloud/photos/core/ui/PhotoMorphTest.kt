/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The geometry of the tile ↔ viewer transition (SPEC §6.2). */
class PhotoMorphTest {
    private val viewer = Rect(0f, 0f, 1000f, 2000f)
    private val tile = Rect(100f, 300f, 300f, 500f)

    /** A 4:3 landscape photo fills the viewer's width. */
    private val fitted = PhotoMorph.fit(4000, 3000, viewer)

    @Test
    fun fitCentresThePhoto() {
        assertEquals(Rect(0f, 625f, 1000f, 1375f), fitted)
        assertEquals(Rect(0f, 0f, 1000f, 2000f), PhotoMorph.fit(1000, 2000, viewer))
        assertEquals("an unknown size fills the viewer", viewer, PhotoMorph.fit(0, 0, viewer))
    }

    @Test
    fun startsCroppedInTheTile() {
        val frame = PhotoMorph.frame(0f, tile, fitted)
        assertEquals(tile, frame.clip)
        // The photo's height fills the square tile; its sides are cut off as in the grid.
        assertEquals(tile.height / fitted.height, frame.scale, DELTA)
        assertEquals(tile.center.x, fitted.center.x * frame.scale + frame.translation.x, DELTA)
        assertEquals(tile.center.y, fitted.center.y * frame.scale + frame.translation.y, DELTA)
    }

    @Test
    fun endsWholeInTheViewer() {
        val frame = PhotoMorph.frame(1f, tile, fitted)
        assertEquals(fitted, frame.clip)
        assertEquals(1f, frame.scale, DELTA)
        assertEquals(Offset.Zero, frame.translation)
    }

    @Test
    fun theClipStaysInsideThePhotoHalfway() {
        val frame = PhotoMorph.frame(HALF, tile, fitted)
        val photo = Rect(
            fitted.left * frame.scale + frame.translation.x,
            fitted.top * frame.scale + frame.translation.y,
            fitted.right * frame.scale + frame.translation.x,
            fitted.bottom * frame.scale + frame.translation.y,
        )
        assertEquals(photo.top, frame.clip.top, DELTA)
        assertEquals(photo.bottom, frame.clip.bottom, DELTA)
        assertTrue(photo.left <= frame.clip.left && photo.right >= frame.clip.right)
    }

    @Test
    fun aDraggedPhotoLandsWhereItWasDragged() {
        val frame = PhotoMorph.frame(1f, tile, fitted, Offset(0f, DRAG))
        assertEquals(fitted.translate(0f, DRAG), frame.clip)
        assertEquals(Offset(0f, DRAG), frame.translation)
    }

    private companion object {
        const val DELTA = 0.001f
        const val HALF = 0.5f
        const val DRAG = 300f
    }
}
