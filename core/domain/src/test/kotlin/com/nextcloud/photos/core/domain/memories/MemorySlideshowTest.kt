/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySlideshowTest {
    @Test
    fun aTitleCardBeforeThePhotos() {
        assertEquals(4, MemorySlideshow.slideCount(3))
        assertEquals(1, MemorySlideshow.slideCount(0))
    }

    @Test
    fun stepsWrapAround() {
        assertEquals(1, MemorySlideshow.next(0, 4))
        assertEquals(0, MemorySlideshow.next(3, 4))
        assertEquals(3, MemorySlideshow.previous(0, 4))
        assertEquals(0, MemorySlideshow.next(0, 0))
    }

    @Test
    fun reducedMotionDissolvesWithoutMoving() {
        assertEquals(1f, MemorySlideshow.driftScale(reducedMotion = true))
        assertTrue(MemorySlideshow.driftScale(reducedMotion = false) > 1f)
        assertTrue(MemorySlideshow.crossfadeMs(true) < MemorySlideshow.crossfadeMs(false))
        assertTrue(MemorySlideshow.DRIFT_MS > MemorySlideshow.INTERVAL_MS)
    }

    @Test
    fun pausedForScreenReaders() {
        assertTrue(MemorySlideshow.startsPlaying(screenReader = false))
        assertFalse(MemorySlideshow.startsPlaying(screenReader = true))
    }

    @Test
    fun musicFadesIn() {
        assertEquals(0f, MemorySlideshow.musicVolume(0))
        assertEquals(0.5f, MemorySlideshow.musicVolume(MemorySlideshow.MUSIC_FADE_IN_MS / 2))
        assertEquals(1f, MemorySlideshow.musicVolume(MemorySlideshow.MUSIC_FADE_IN_MS * 3))
    }
}
