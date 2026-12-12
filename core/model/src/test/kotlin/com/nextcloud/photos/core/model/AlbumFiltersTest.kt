/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** An album's smart filters (AL-6) in the server's `nc:filters` JSON. */
class AlbumFiltersTest {
    @Test
    fun readsTheServersForm() {
        val filters = AlbumFilters.decode(
            """{"date-range":[{"start":1735689600000,"end":1738281600000}],"places":["Lisbon"],"name":["beach"]}""",
        )
        assertEquals(
            listOf(AlbumFilters.DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31))),
            filters.dateRanges,
        )
        assertEquals(listOf("Lisbon"), filters.places)
        assertEquals(listOf("beach"), filters.names)
    }

    @Test
    fun writesWhatItReadAndKeepsUnknownFilters() {
        val text = """{"date-range":[{"start":1735689600000,"end":1738281600000}],"places":["Lisbon"],""" +
            """"name":[],"colour":["blue"]}"""
        val filters = AlbumFilters.decode(text)
        assertEquals(text, filters.encode())
        // Tags only when there are some.
        assertTrue(filters.copy(tags = listOf("Beach")).encode().contains(""""tags":["Beach"]"""))
    }

    @Test
    fun nothingOrSomethingElseIsNoFilter() {
        assertTrue(AlbumFilters.decode(null).isEmpty)
        assertTrue(AlbumFilters.decode("").isEmpty)
        assertTrue(AlbumFilters.decode("[1]").isEmpty)
        assertTrue(AlbumFilters.decode("""{"date-range":[],"places":[]}""").isEmpty)
        assertEquals("""{"date-range":[],"places":[],"name":[]}""", AlbumFilters().encode())
    }
}
