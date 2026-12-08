/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.widgets

import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.WidgetInterval
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Widgets (SPEC §7.22): the rotation (as photos-apple `AmbientTests`), which photos, refresh and bitmap sizes. */
class WidgetPhotosTest {
    private val hour = WidgetInterval.HOUR.millis

    @Test
    fun seedIsFnv1aAndStable() {
        assertEquals(0xcbf29ce484222325uL, PhotoRotation.seed(""))
        // The published FNV-1a 64-bit test vector.
        assertEquals(0xaf63dc4c8601ec8cuL, PhotoRotation.seed("a"))
        assertEquals(PhotoRotation.seed("favorites"), PhotoRotation.seed("favorites"))
        assertNotEquals(PhotoRotation.seed("favorites"), PhotoRotation.seed("album:7"))
    }

    @Test
    fun shuffledOrderIsAStablePermutation() {
        val order = PhotoRotation.shuffledOrder(30, 42uL)
        assertEquals((0 until 30).toList(), order.sorted())
        assertArrayEquals(order, PhotoRotation.shuffledOrder(30, 42uL))
        assertTrue(!order.contentEquals(PhotoRotation.shuffledOrder(30, 43uL)))
        assertArrayEquals(intArrayOf(0), PhotoRotation.shuffledOrder(1, 1uL))
        assertEquals(0, PhotoRotation.shuffledOrder(0, 1uL).size)
    }

    @Test
    fun slotsAreCountedFrom1970() {
        assertEquals(0L, PhotoRotation.slot(hour - 1, hour))
        assertEquals(1L, PhotoRotation.slot(hour, hour))
        assertEquals(2 * hour, PhotoRotation.nextChange(hour + 5, hour))
        assertEquals(2, PhotoRotation.position(12, 5))
    }

    @Test
    fun everyPhotoComesOnceBeforeAnyComesAgain() {
        val photos = (1L..7L).toList()
        val seed = PhotoRotation.seed("favorites")
        val week = (0 until 7).map { WidgetPhotos.pick(photos, it * hour, hour, seed) }
        assertEquals(photos.toSet(), week.toSet())
        // In order without shuffling, one per slot.
        assertEquals(listOf(1L, 2L, 3L), (0 until 3).map { WidgetPhotos.pick(photos, it * hour, hour, null) })
    }

    @Test
    fun photosWithoutPreviewOnTheDeviceArePassedOver() {
        val photos = (1L..5L).toList()
        assertEquals(3L, WidgetPhotos.pick(photos, hour, hour, null) { it != 2L })
        assertNull(WidgetPhotos.pick(photos, 0, hour, null) { false })
        assertNull(WidgetPhotos.pick(emptyList<Long>(), 0, hour, null))
    }

    @Test
    fun onlyStillImagesThatAreNotArchived() {
        val entries = listOf(
            entry(1, MediaKind.IMAGE, "/Photos/a.jpg"),
            entry(2, MediaKind.VIDEO, "/Photos/b.mp4"),
            entry(3, MediaKind.IMAGE, "/.archive/Photos/c.jpg"),
            entry(4, MediaKind.IMAGE, "/Photos/.archive-not/d.jpg"),
        )
        assertEquals(listOf(1L, 4L), WidgetPhotos.eligible(entries).map { it.fileId })
        val many = (1L..600L).map { entry(it, MediaKind.IMAGE, "/p/$it.jpg") }
        assertEquals(WidgetPhotos.LIMIT, WidgetPhotos.eligible(many).size)
    }

    @Test
    fun memoriesAreOnThisDayElseTheYearInReviewElseTheNewestTrip() {
        val day = LocalDate.of(2026, 12, 8)
        fun memory(id: String, kind: MemoryKind, items: List<Long>) = Memory(id, kind, day, day, items.first(), items)
        val recap = memory("recap-2025", MemoryKind.YearRecap(2025), listOf(20, 21))
        val trip = memory("trip-1", MemoryKind.Trip(listOf("Rome")), listOf(30))
        val onThisDay = listOf(
            memory("years-1", MemoryKind.YearsAgo(1), listOf(1, 2)),
            memory("years-3", MemoryKind.YearsAgo(3), listOf(3)),
        )
        assertEquals(listOf(1L, 2L, 3L), WidgetPhotos.memoryPhotos(MemoriesSnapshot(onThisDay, recap, listOf(trip))))
        assertEquals(listOf(20L, 21L), WidgetPhotos.memoryPhotos(MemoriesSnapshot(recap = recap, trips = listOf(trip))))
        assertEquals(listOf(30L), WidgetPhotos.memoryPhotos(MemoriesSnapshot(trips = listOf(trip))))
        assertEquals(emptyList<Long>(), WidgetPhotos.memoryPhotos(MemoriesSnapshot()))
    }

    @Test
    fun refreshFollowsTheShortestIntervalWithinWorkManagersLimits() {
        assertNull(WidgetRefresh.periodMillis(emptyList()))
        assertEquals(
            WidgetInterval.FIFTEEN_MINUTES.millis,
            WidgetRefresh.periodMillis(listOf(WidgetInterval.DAY, WidgetInterval.FIFTEEN_MINUTES)),
        )
        // A frame that changes daily is still drawn every hour, so On this day follows the day.
        assertEquals(hour, WidgetRefresh.periodMillis(listOf(WidgetInterval.DAY, WidgetInterval.THREE_HOURS)))
    }

    @Test
    fun bitmapsFitTheWidgetAndTheSystemsLimit() {
        // A 2×2 widget on a 1080 × 2400 phone: its own size.
        assertEquals(500, WidgetBitmaps.maxEdge(500, 480, 1080, 2400))
        // A large widget on a tablet: at most 1200.
        assertEquals(WidgetBitmaps.MAX_EDGE, WidgetBitmaps.maxEdge(2000, 1600, 2560, 1600))
        // A small screen limits it to a quarter of 1.5 × its pixels.
        assertEquals(293, WidgetBitmaps.maxEdge(1000, 1000, 480, 480))
        assertEquals(4, WidgetBitmaps.sampleSize(4096, 3072, 1000))
        assertEquals(1, WidgetBitmaps.sampleSize(1024, 768, 1000))
    }

    private fun entry(id: Long, kind: MediaKind, path: String) = TimelineEntry(
        fileId = id,
        captureTime = id,
        kind = kind,
        mimeType = if (kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg",
        etag = "e$id",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        path = path,
    )
}
