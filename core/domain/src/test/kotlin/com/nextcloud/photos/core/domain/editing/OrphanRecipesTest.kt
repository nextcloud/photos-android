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

/** The rules of iOS `OrphanRecipes.plan` (iOS SPEC §22.5.3). */
class OrphanRecipesTest {
    private val t0 = 1_800_000_000L
    private val day = 86_400L

    @Test
    fun onlyWhatIsGoneEverywhereIsMarkedThenRemovedAfterTheGrace() {
        // 2 moved elsewhere, 3 in the trash bin, 4 deleted for good.
        val first = OrphanRecipes.plan(
            setOf(2, 3, 4),
            existing = setOf(2),
            trashed = setOf(3),
            marks = emptyMap(),
            now = t0,
        )
        assertEquals(emptySet<Long>(), first.remove)
        assertEquals(mapOf(4L to t0), first.marks)
        val early = OrphanRecipes.plan(setOf(4), emptySet(), emptySet(), first.marks, now = t0 + 29 * day)
        assertTrue(early.remove.isEmpty())
        assertEquals(mapOf(4L to t0), early.marks)
        val late = OrphanRecipes.plan(setOf(4), emptySet(), emptySet(), early.marks, now = t0 + 30 * day)
        assertEquals(setOf(4L), late.remove)
        assertTrue(late.marks.isEmpty())
    }

    /** A photo found again (restored, moved back) loses its mark and starts over. */
    @Test
    fun foundAgainStartsOver() {
        val marked = OrphanRecipes.plan(setOf(5), emptySet(), emptySet(), emptyMap(), t0).marks
        val found = OrphanRecipes.plan(setOf(5), setOf(5), emptySet(), marked, t0 + 2 * day).marks
        assertTrue(found.isEmpty())
        val again = OrphanRecipes.plan(setOf(5), emptySet(), emptySet(), found, t0 + 4 * day)
        assertEquals(mapOf(5L to t0 + 4 * day), again.marks)
        assertTrue(OrphanRecipes.plan(setOf(5), emptySet(), emptySet(), again.marks, t0 + 31 * day).remove.isEmpty())
    }

    @Test
    fun aLookIsDueOnceADay() {
        assertTrue(OrphanRecipes.isDue(null, t0))
        assertFalse(OrphanRecipes.isDue(t0, t0 + 3600))
        assertTrue(OrphanRecipes.isDue(t0, t0 + day))
        // The clock went back: look again.
        assertTrue(OrphanRecipes.isDue(t0, t0 - 10))
    }
}
