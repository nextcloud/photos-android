/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Forgiving matching for the command palette (as iOS `FuzzyMatch`). */
class FuzzyMatchTest {
    private fun score(query: String, name: String, keywords: List<String> = emptyList()) =
        FuzzyMatch.score(query, name, keywords)

    @Test
    fun wholeWordsBeforeStartsBeforeInsides() {
        assertEquals(1.0, FuzzyMatch.wordScore("lisbon", "lisbon"), 0.0)
        assertEquals(0.9, FuzzyMatch.wordScore("lis", "lisbon"), 0.0)
        assertEquals(0.6, FuzzyMatch.wordScore("sbo", "lisbon"), 0.0)
    }

    @Test
    fun typosAndAbbreviations() {
        assertNotNull(score("lisbn", "Lisbon"))
        assertNotNull(score("lsibon", "Lisbon"))
        assertNotNull(score("lsbn", "Lisbon"))
        assertTrue(score("lisbn", "Lisbon")!! > score("lsbn", "Lisbon")!!)
        assertNull(score("xyz", "Lisbon"))
    }

    @Test
    fun severalWordsCaseAndDiacritics() {
        assertNotNull(score("sum 19", "Summer 2019"))
        assertNotNull(score("evora", "Évora"))
        assertNotNull(score("newal", "New album"))
        // Every word must match.
        assertNull(score("summer paris", "Summer 2019"))
    }

    @Test
    fun keywordsCountLessThanTheName() {
        val byKeyword = score("trash", "Recently deleted", listOf("trash", "bin"))!!
        assertEquals(0.75, byKeyword, 0.02)
        assertTrue(score("deleted", "Recently deleted")!! > byKeyword)
    }

    @Test
    fun theWholeNameAndFewerOtherWordsComeFirst() {
        assertTrue(score("lisbon", "Lisbon")!! > score("lisbon", "Lisbon airport")!!)
        assertTrue(score("summer 2019", "Summer 2019")!! > score("2019 summer", "Summer 2019")!!)
    }
}
