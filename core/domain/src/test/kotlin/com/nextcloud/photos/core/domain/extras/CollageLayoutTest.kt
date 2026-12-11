/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Collage layouts and the choice of photos (SPEC §8, as photos-apple `CollageLayoutTests`, `CollagePickerTests`). */
class CollageLayoutTest {
    private fun photos(aspects: List<Double>) = aspects.mapIndexed { index, aspect -> CollagePhoto(index + 1L, aspect) }

    private fun CollageRect.contains(other: CollageRect) =
        other.x >= x - TOLERANCE && other.y >= y - TOLERANCE && other.maxX <= maxX + TOLERANCE &&
            other.maxY <= maxY + TOLERANCE

    /** Cells lie inside the canvas and do not overlap (prints may: they are laid on top of each other). */
    private fun assertTidy(layout: CollageLayout) {
        val canvas = CollageRect(0.0, 0.0, layout.canvasWidth, layout.canvasHeight).inset(-0.5, -0.5)
        layout.cells.forEach { cell ->
            assertTrue(canvas.contains(cell.frame))
            assertTrue(CollageRect.UNIT.contains(cell.crop))
        }
        val flat = layout.cells.filterNot { it.isPrint }
        flat.forEachIndexed { i, a ->
            flat.drop(i + 1).forEach { b ->
                val overlap = a.frame.intersection(b.frame)
                assertTrue(overlap.width < 0.5 || overlap.height < 0.5)
            }
        }
        val title = layout.titleFrame
        if (title != null && !layout.titleOverPhoto) {
            flat.forEach { assertTrue(it.frame.inset(0.5, 0.5).intersection(title).isEmpty) }
        }
    }

    @Test
    fun everyStyleIsTidyForEveryCount() {
        val shapes = listOf(1.5, 0.75, 1.0, 1.33, 0.56)
        for (style in CollageStyle.entries) {
            for (count in 1..12) {
                val aspects = (0 until count).map { shapes[it % shapes.size] }
                for ((width, height) in listOf(1000.0 to 1000.0, 1200.0 to 1500.0, 1800.0 to 1200.0)) {
                    val layout = CollageLayouts.layout(style, photos(aspects), width, height, hasTitle = count % 2 == 0)
                    val expected = minOf(count, style.maxPhotos)
                    assertEquals(expected, layout.cells.size)
                    assertEquals((0 until expected).toSet(), layout.cells.map { it.index }.toSet())
                    assertTidy(layout)
                }
            }
        }
    }

    @Test
    fun gridUsesNearlySquareCellsAndAShorterLastRowFillsTheWidth() {
        val layout = CollageLayouts.layout(CollageStyle.GRID, photos(List(5) { 1.0 }), 1000.0, 1000.0, false)
        val rows = layout.cells.groupBy { it.frame.y.toInt() }
        assertEquals(2, rows.size)
        val last = rows.getValue(rows.keys.max())
        assertEquals(920.0, last.sumOf { it.frame.width } + 15 * (last.size - 1), 1.0)
    }

    @Test
    fun mosaicKeepsPhotosCloseToTheirShape() {
        val aspects = listOf(1.5, 1.5, 0.75, 1.0, 1.5, 0.75)
        val layout = CollageLayouts.layout(CollageStyle.MOSAIC, photos(aspects), 1000.0, 1000.0, false)
        layout.cells.forEach { cell ->
            val ratio = cell.frame.width / cell.frame.height / aspects[cell.index]
            assertTrue(ratio > 0.6 && ratio < 1.7)
        }
        // The rows fill the area to its bottom edge.
        assertEquals(960.0, layout.cells.maxOf { it.frame.maxY }, 1.0)
    }

    @Test
    fun magazineMakesTheFirstPhotoLargestAndPutsTheTitleOnIt() {
        val layout = CollageLayouts.layout(
            CollageStyle.MAGAZINE,
            photos(listOf(1.5, 1.0, 1.0, 1.0, 1.0)),
            1200.0,
            1500.0,
            true,
        )
        val hero = layout.cells.first { it.index == 0 }
        layout.cells.filter { it.index != 0 }.forEach {
            assertTrue(it.frame.width * it.frame.height < hero.frame.width * hero.frame.height)
        }
        assertTrue(layout.titleOverPhoto)
        assertTrue(hero.frame.contains(layout.titleFrame!!))
    }

    @Test
    fun polaroidPrintsAreSquarePhotosTurnedALittleAndTheSameForTheSameSeed() {
        val aspects = listOf(1.5, 0.75, 1.0, 1.3)
        val first = CollageLayouts.layout(CollageStyle.POLAROID, photos(aspects), 1000.0, 1000.0, false, seed = 7u)
        val again = CollageLayouts.layout(CollageStyle.POLAROID, photos(aspects), 1000.0, 1000.0, false, seed = 7u)
        assertEquals(first, again)
        first.cells.forEach { cell ->
            assertTrue(cell.isPrint)
            assertTrue(abs(cell.photoFrame.width - cell.photoFrame.height) < 0.5)
            assertTrue(abs(cell.rotation) <= 6)
            assertTrue(cell.frame.contains(cell.photoFrame))
        }
    }

    @Test
    fun seededGeneratorIsIosSplitMix() {
        // photos-apple SeededGenerator(seed: 0): state = golden, the first value mixes twice the golden ratio.
        assertEquals(0x6E78_9E6A_A1B9_65F4uL, SeededGenerator(0u).next())
    }

    @Test
    fun cropKeepsTheFocusInView() {
        // A tall photo in a wide cell, the face near the top: the crop starts high enough to hold it.
        val face = CollageRect(0.4, 0.1, 0.2, 0.15)
        val crop = CollageLayouts.crop(0.75, 1.5, face)
        assertEquals(1.0, crop.width, EPSILON)
        assertEquals(0.5, crop.height, EPSILON)
        assertTrue(crop.contains(face))
        // A wide photo in a square cell, the subject on the right edge: the crop slides right, not out of the picture.
        val right = CollageLayouts.crop(2.0, 1.0, CollageRect(0.85, 0.3, 0.15, 0.3))
        assertEquals(1.0, right.maxX, EPSILON)
        assertEquals(0.5, right.width, EPSILON)
        // A focus larger than the crop keeps its top.
        assertEquals(0.2, CollageLayouts.crop(1.0, 2.0, CollageRect(0.0, 0.2, 1.0, 0.8)).y, EPSILON)
    }

    @Test
    fun partitionKeepsOrderAndUsesEveryRow() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), CollageLayouts.partition(List(6) { 1.0 }, 3))
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), CollageLayouts.partition(listOf(3.0, 0.5, 0.5), 3))
        assertEquals(listOf(listOf(0), listOf(1)), CollageLayouts.partition(listOf(1.0, 1.0), 5))
    }

    @Test
    fun picksFavouritesAndSpreadsTheRestOverTime() {
        val start = 1_748_736_000L // 2025-06-01
        val items = (1L..40L).map { item(it, start + it * HOUR, favorite = it == 33L) } +
            listOf(item(99, start + DAY, kind = MediaKind.VIDEO), item(98, start + DAY, name = "Screenshot 1.jpg"))
        val picked = CollagePicker.pick(items, count = 6)
        assertEquals(6, picked.size)
        assertEquals(33L, picked.first().fileId)
        assertFalse(picked.any { it.fileId == 99L || it.fileId == 98L })
        // The others in time order and from across the day.
        val rest = picked.drop(1).map { it.captureTime }
        assertEquals(rest.sorted(), rest)
        assertTrue(rest.last() - rest.first() > 20 * HOUR)
    }

    @Test
    fun swappingTwoPhotos() {
        assertEquals(listOf(1L, 4L, 3L, 2L), CollagePicker.swapped(listOf(1L, 2L, 3L, 4L), 2, 4))
        assertEquals(listOf(1L, 2L, 3L), CollagePicker.swapped(listOf(1L, 2L, 3L), 2, 9))
    }

    private fun item(
        id: Long,
        time: Long,
        favorite: Boolean = false,
        kind: MediaKind = MediaKind.IMAGE,
        name: String? = null,
    ) = MediaItem(
        fileId = id, path = "/Photos/${name ?: "p$id.jpg"}", name = name ?: "p$id.jpg",
        mimeType = if (kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg", kind = kind, size = 1, etag = "e",
        modifiedTime = 0, uploadTime = null, captureTime = time, width = 4000, height = 3000,
        latitude = null, longitude = null, place = null, placeCountry = null, favorite = favorite, permissions = null,
        mountType = null, ownerId = null, hasPreview = true, blurHash = null, livePhotoPeer = null,
        isLivePhotoVideo = false, caption = null,
    )

    private companion object {
        const val TOLERANCE = 1e-9
        const val EPSILON = 1e-9
        const val HOUR = 3600L
        const val DAY = 86_400L
    }
}
