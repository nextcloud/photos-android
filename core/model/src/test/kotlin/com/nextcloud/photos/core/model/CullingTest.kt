/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import com.nextcloud.photos.core.model.CullingTags.Meaning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ratings and flags as system tags (as iOS `CullingTests`). */
class CullingTest {
    @Test
    fun tagNamesHaveTheirMeaning() {
        assertEquals(listOf("★", "★★", "★★★", "★★★★", "★★★★★"), CullingTags.ratingNames)
        assertEquals(Meaning.Rating(3), CullingTags.meaning("★★★"))
        assertEquals(Meaning.Rating(2), CullingTags.meaning(" ★★ "))
        assertEquals(Meaning.Flag(CullingFlag.PICK), CullingTags.meaning("Pick"))
        // A tag of another case that the server reused.
        assertEquals(Meaning.Flag(CullingFlag.PICK), CullingTags.meaning("pick"))
        assertEquals(Meaning.Flag(CullingFlag.REJECT), CullingTags.meaning("REJECTED"))
        assertNull(CullingTags.meaning("★★★★★★"))
        assertNull(CullingTags.meaning("Picks"))
        assertNull(CullingTags.meaning(""))
        assertEquals("★★★★", CullingTags.name(Meaning.Rating(4)))
        assertNull(CullingTags.name(Meaning.Flag(CullingFlag.NONE)))
    }

    @Test
    fun markOfTagsHighestRatingAndPickWin() {
        assertEquals(CullingMark(2, CullingFlag.REJECT), CullingTags.mark(listOf("Dog", "★★", "Rejected")))
        // Rated on two devices at once: the higher one counts.
        assertEquals(4, CullingTags.mark(listOf("★★★★", "★")).rating)
        // Picked and rejected: "Delete rejected" must never take a picked photo.
        assertEquals(CullingFlag.PICK, CullingTags.mark(listOf("Rejected", "Pick")).flag)
        assertTrue(CullingTags.mark(listOf("Holiday")).isEmpty)
    }

    @Test
    fun changesTouchOnlyWhatDiffers() {
        val target = CullingMark(3, CullingFlag.PICK)
        var change = CullingTags.changes(listOf("★", "Pick"), target)
        assertEquals(setOf("★"), change.remove)
        assertEquals(setOf<Meaning>(Meaning.Rating(3)), change.add)
        change = CullingTags.changes(listOf("★★★", "pick"), target)
        assertTrue(change.isEmpty)
        // Clearing removes every culling tag, also duplicates of another case.
        change = CullingTags.changes(listOf("★★", "★★★★", "Rejected", "rejected"), CullingMark.NONE)
        assertEquals(setOf("★★", "★★★★", "Rejected", "rejected"), change.remove)
        assertTrue(change.add.isEmpty())
        // A duplicate of a wanted tag is removed, one copy stays.
        change = CullingTags.changes(listOf("Pick", "PICK"), CullingMark(flag = CullingFlag.PICK))
        assertEquals(1, change.remove.size)
        assertTrue(change.add.isEmpty())
    }

    @Test
    fun keysAndCommands() {
        assertEquals(CullingCommand.Flag(CullingFlag.PICK), CullingCommand.ofKey('p'))
        assertEquals(CullingCommand.Flag(CullingFlag.REJECT), CullingCommand.ofKey('X'))
        assertEquals(CullingCommand.Flag(CullingFlag.NONE), CullingCommand.ofKey('u'))
        assertEquals(CullingCommand.Rate(0), CullingCommand.ofKey('0'))
        assertEquals(CullingCommand.Rate(5), CullingCommand.ofKey('5'))
        assertNull(CullingCommand.ofKey('6'))
        assertNull(CullingCommand.ofKey('c'))
        val mark = CullingMark(2, CullingFlag.REJECT)
        assertEquals(CullingMark(4, CullingFlag.REJECT), CullingCommand.Rate(4).applied(mark))
        assertEquals(CullingMark(2), CullingCommand.Flag(CullingFlag.NONE).applied(mark))
        assertEquals(5, CullingMark(9).rating)
    }

    @Test
    fun filtersMatchMarks() {
        val picked = CullingMark(4, CullingFlag.PICK)
        val rejected = CullingMark(1, CullingFlag.REJECT)
        val plain = CullingMark.NONE
        assertTrue(CullingFilter.Picks.matches(picked) && !CullingFilter.Picks.matches(rejected))
        assertTrue(CullingFilter.Rejected.matches(rejected) && !CullingFilter.Rejected.matches(plain))
        assertTrue(CullingFilter.Unflagged.matches(plain) && !CullingFilter.Unflagged.matches(picked))
        assertTrue(CullingFilter.NotRejected.matches(picked) && !CullingFilter.NotRejected.matches(rejected))
        assertTrue(CullingFilter.Rating(3).matches(picked))
        assertFalse(CullingFilter.Rating(3).matches(rejected))
        assertTrue(CullingFilter.Unrated.matches(plain) && !CullingFilter.Unrated.matches(rejected))
        assertTrue(CullingFilter.All.matches(rejected))
    }
}
