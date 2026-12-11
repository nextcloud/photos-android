/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The daily wallpaper from an album (SPEC §7.22). */
class WallpaperRotationTest {
    private val day = LocalDate.of(2026, 12, 11)

    @Test
    fun everyPhotoComesOnceBeforeAnyComesAgain() {
        val photos = (1L..10L).toList()
        val days = (0L until 10L).map { WallpaperRotation.pick(photos, 7, day.plusDays(it)) }
        assertEquals(photos.toSet(), days.toSet())
        // The eleventh day starts the round again.
        assertEquals(days.first(), WallpaperRotation.pick(photos, 7, day.plusDays(10)))
    }

    @Test
    fun theSameAllDayAndAnotherOrderForAnotherAlbum() {
        val photos = (1L..30L).toList()
        assertEquals(WallpaperRotation.pick(photos, 7, day), WallpaperRotation.pick(photos, 7, day))
        val first = (0L until 30L).map { WallpaperRotation.pick(photos, 7, day.plusDays(it)) }
        val other = (0L until 30L).map { WallpaperRotation.pick(photos, 8, day.plusDays(it)) }
        assertNotEquals(first, other)
    }

    @Test
    fun aPhotoThatCannotBeLoadedIsPassedOver() {
        val photos = (1L..5L).toList()
        val chosen = WallpaperRotation.pick(photos, 7, day)!!
        val next = WallpaperRotation.pick(photos, 7, day) { it != chosen }
        assertNotEquals(chosen, next)
        assertNotNull(next)
        assertNull(WallpaperRotation.pick(photos, 7, day) { false })
        assertNull(WallpaperRotation.pick(emptyList<Long>(), 7, day))
    }
}
