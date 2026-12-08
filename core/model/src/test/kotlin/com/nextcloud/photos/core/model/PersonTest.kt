/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonTest {
    private val anna = Person(1, "Anna", count = 3)
    private val unnamed = Person(2, "2", count = 3)

    @Test
    fun recognizeNamesUnnamedPeopleByTheirId() {
        assertTrue(unnamed.unnamed)
        assertFalse(anna.unnamed)
        assertFalse(People.isUnnamed(""))
        assertFalse(People.isUnnamed("R2D2"))
    }

    @Test
    fun namesAreCheckedBeforeTheyAreSent() {
        val people = listOf(anna, unnamed)
        assertEquals(NameProblem.EMPTY, People.problem("  ", people))
        assertEquals(NameProblem.DIGITS, People.problem("2024", people))
        assertEquals(NameProblem.SLASH, People.problem("A/B", people))
        assertEquals(NameProblem.TAKEN, People.problem(" anna ", people, current = unnamed))
        // Renaming Anna to Anna (another case) is no conflict with herself.
        assertNull(People.problem("ANNA", people, current = anna))
        assertNull(People.problem("Bob", people))
    }

    @Test
    fun mostPhotosFirstThenNamedBeforeUnnamed() {
        val bob = Person(3, "bob", count = 9)
        assertEquals(listOf(bob, anna, unnamed), People.sorted(listOf(unnamed, anna, bob)))
    }

    @Test
    fun theCoverIsASquareAroundTheFaceWithMargin() {
        // A face of 10 % of a 1000 × 500 photo, in its middle.
        val crop = People.coverCrop(FaceBox(0.45, 0.45, 0.1, 0.1), 1000, 500)
        // The larger side is 100 px, with the margin 140 px.
        assertEquals(0.43, crop.left, DELTA)
        assertEquals(0.57, crop.right, DELTA)
        assertEquals(0.36, crop.top, DELTA)
        assertEquals(0.64, crop.bottom, DELTA)
    }

    @Test
    fun theCoverStaysInsideThePhoto() {
        // A face in the top left corner.
        val crop = People.coverCrop(FaceBox(0.0, 0.0, 0.2, 0.2), 400, 400)
        assertEquals(0.0, crop.left, DELTA)
        assertEquals(0.0, crop.top, DELTA)
        assertEquals(0.28, crop.right, DELTA)
        // A face larger than the photo allows: the whole short side.
        val big = People.coverCrop(FaceBox(0.1, 0.0, 0.8, 1.0), 800, 600)
        assertEquals(1.0, big.bottom - big.top, DELTA)
        // No face: the centre square.
        assertEquals(CoverCrop(0.125, 0.0, 0.875, 1.0), People.coverCrop(null, 800, 600))
    }

    @Test
    fun withoutTheSizeOfThePhotoThereIsNoCrop() {
        assertNull(PersonCover(1, "", FaceBox(0.1, 0.1, 0.1, 0.1)).crop)
        assertEquals(CoverCrop(0.0, 0.0, 1.0, 1.0), PersonCover(1, "", null, 100, 100).crop)
    }

    private companion object {
        const val DELTA = 1e-9
    }
}
