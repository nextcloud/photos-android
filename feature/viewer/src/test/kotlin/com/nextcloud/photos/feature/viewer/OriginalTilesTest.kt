/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalTilesTest {
    private val page = Size(1000f, 2000f)

    /** A 48 MP photo, 8000 × 6000. */
    private val photo = IntSize(8000, 6000)

    @Test
    fun fitsCentred() {
        // 8000 × 6000 into 1000 × 2000: 1000 × 750, centred vertically.
        assertEquals(Rect(0f, 625f, 1000f, 1375f), OriginalTiles.fitRect(page, photo))
    }

    @Test
    fun theOriginalIsNeededOnlyBeyondThePreview() {
        // The 4096 preview is 4096 px wide; fitted the photo is 1000 px wide on screen.
        assertFalse(OriginalTiles.beyondPreview(page, photo, scale = 1f))
        assertFalse(OriginalTiles.beyondPreview(page, photo, scale = 4f))
        assertTrue(OriginalTiles.beyondPreview(page, photo, scale = 5f))
        // Photos no bigger than the preview never need it.
        assertFalse(OriginalTiles.beyondPreview(page, IntSize(4000, 3000), scale = 8f))
    }

    @Test
    fun visibleRectFollowsZoomAndPan() {
        assertEquals(Rect(0f, 0f, 1000f, 2000f), OriginalTiles.visibleRect(page, 1f, Offset.Zero))
        // Twice the size, centred: the middle quarter.
        assertEquals(Rect(250f, 500f, 750f, 1500f), OriginalTiles.visibleRect(page, 2f, Offset.Zero))
        // Moved right by 500 screen px: the page's left part comes into view.
        assertEquals(Rect(0f, 500f, 500f, 1500f), OriginalTiles.visibleRect(page, 2f, Offset(500f, 0f)))
    }

    @Test
    fun sampleSizeIsThePowerOfTwoThatStaysSharp() {
        assertEquals(1, OriginalTiles.sampleSize(1f))
        assertEquals(1, OriginalTiles.sampleSize(3f))
        assertEquals(1, OriginalTiles.sampleSize(0.6f))
        assertEquals(2, OriginalTiles.sampleSize(0.5f))
        assertEquals(2, OriginalTiles.sampleSize(0.3f))
        assertEquals(8, OriginalTiles.sampleSize(0.125f))
    }

    @Test
    fun tilesCoverTheVisibleAreaOnly() {
        val tiles = OriginalTiles.tiles(photo, IntRect(500, 500, 1600, 1000), sample = 1)
        assertEquals(
            listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 0 to 1, 1 to 1, 2 to 1, 3 to 1),
            tiles.map { it.column to it.row },
        )
        assertEquals(IntRect(512, 512, 1024, 1024), tiles.first { it.column == 1 && it.row == 1 }.rect)
        // At 1/4 a tile spans 2048 image pixels; the last one is cut at the photo's edge.
        val coarse = OriginalTiles.tiles(photo, IntRect(0, 0, 8000, 6000), sample = 4)
        assertEquals(12, coarse.size)
        assertEquals(IntRect(6144, 4096, 8000, 6000), coarse.last().rect)
        assertTrue(OriginalTiles.tiles(photo, IntRect(9000, 0, 9500, 100), sample = 1).isEmpty())
    }

    @Test
    fun visibleTilesAtTheZoomShown() {
        val fitted = OriginalTiles.fitRect(page, photo)
        // Zoomed 8×: 8 screen px per page px, 1/8 page px per image px → one image px is one screen px.
        val visible = OriginalTiles.visibleRect(page, 8f, Offset.Zero)
        val tiles = OriginalTiles.visibleTiles(fitted, photo, visible, scale = 8f)
        assertTrue(tiles.all { it.sample == 1 })
        // The middle 1000 × 2000 image px (cut to the photo's height): x 3500–4500, y 2000–4000.
        val covered = IntRect(
            tiles.minOf { it.rect.left },
            tiles.minOf { it.rect.top },
            tiles.maxOf { it.rect.right },
            tiles.maxOf { it.rect.bottom },
        )
        assertTrue(covered.left <= 3500 && covered.right >= 4500 && covered.top <= 2000 && covered.bottom >= 4000)
        assertTrue(covered.left > 3000 && covered.right < 5000)
        // Drawn exactly where the photo's pixels are on the page.
        val tile = tiles.first()
        val rect = OriginalTiles.pageRect(tile, fitted, photo)
        assertEquals(tile.rect.left / 8f, rect.left, 0.001f)
        assertEquals(625f + tile.rect.top / 8f, rect.top, 0.001f)
    }

    @Test
    fun turnedPhotosReadTheRightPartOfTheFile() {
        val raw = IntSize(4000, 3000)
        assertEquals(IntSize(3000, 4000), OriginalTiles.orientedSize(raw, 6))
        assertEquals(raw, OriginalTiles.orientedSize(raw, 3))
        val shown = IntRect(0, 0, 100, 200)
        assertEquals(shown, OriginalTiles.rawRect(shown, raw, 1))
        assertEquals(IntRect(3900, 0, 4000, 200), OriginalTiles.rawRect(shown, raw, 2))
        assertEquals(IntRect(3900, 2800, 4000, 3000), OriginalTiles.rawRect(shown, raw, 3))
        assertEquals(IntRect(0, 2800, 100, 3000), OriginalTiles.rawRect(shown, raw, 4))
        assertEquals(IntRect(0, 0, 200, 100), OriginalTiles.rawRect(shown, raw, 5))
        // Turned 90° clockwise when shown: the shown top-left corner is the file's bottom-left.
        assertEquals(IntRect(0, 2900, 200, 3000), OriginalTiles.rawRect(shown, raw, 6))
        assertEquals(IntRect(3800, 2900, 4000, 3000), OriginalTiles.rawRect(shown, raw, 7))
        assertEquals(IntRect(3800, 0, 4000, 100), OriginalTiles.rawRect(shown, raw, 8))
    }

    @Test
    fun onlyRegionDecodableFormatsLoadOriginals() {
        assertTrue(RegionDecoding.supported("image/jpeg", 26))
        assertTrue(RegionDecoding.supported("image/PNG", 26))
        assertTrue(RegionDecoding.supported("image/webp", 26))
        assertFalse(RegionDecoding.supported("image/heic", 27))
        assertTrue(RegionDecoding.supported("image/heic", 28))
        assertFalse(RegionDecoding.supported("image/avif", 30))
        assertTrue(RegionDecoding.supported("image/avif", 31))
        assertFalse(RegionDecoding.supported("image/x-dcraw", 36))
        assertFalse(RegionDecoding.supported("image/x-adobe-dng", 36))
        assertFalse(RegionDecoding.supported("image/tiff", 36))
        assertFalse(RegionDecoding.supported("image/gif", 36))
    }
}
