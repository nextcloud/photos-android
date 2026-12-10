/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.slideshow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The family slideshow's order (SPEC §9, as photos-apple `FamilySlideshowTests`). */
class FamilySlideshowTest {
    private val ids = (1L..10L).toList()

    @Test
    fun everyPhotoOncePerRound() {
        repeat(5) { round -> assertEquals(ids, FamilySlideshow.round(ids, 42u, round).sorted()) }
    }

    @Test
    fun theSameSeedGivesTheSameOrder() {
        assertEquals(FamilySlideshow.round(ids, 7u, 3), FamilySlideshow.round(ids.reversed(), 7u, 3))
        assertNotEquals(FamilySlideshow.round(ids, 7u, 0), FamilySlideshow.round(ids, 8u, 0))
    }

    @Test
    fun neverTheSamePhotoTwiceInARow() {
        for (seed in 0uL until 50uL) {
            val shown = (0L until ids.size * 6L).map { FamilySlideshow.photo(ids, seed, it) }
            shown.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        }
    }

    @Test
    fun twoPhotosTakeTurnsAndNoneIsNothing() {
        assertEquals(listOf(1L, 2L, 1L, 2L), (0L until 4L).map { FamilySlideshow.photo(listOf(2, 1), 1u, it) })
        assertNull(FamilySlideshow.photo(emptyList(), 1u, 0))
    }

    @Test
    fun splitMix64MatchesTheReference() {
        // The published SplitMix64 sequence for seed 0 (as Swift's and Java's SplittableRandom).
        val generator = FamilySlideshow.SplitMix64(0u)
        assertEquals(0xE220A8397B1DCDAFuL, generator.next())
        assertEquals(0x6E789E6AA1B965F4uL, generator.next())
    }
}
