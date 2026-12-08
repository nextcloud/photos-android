/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.memories

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.Locale

/** Memory titles and date lines (SPEC §7.12, as iOS `MemoriesTests` and `MemoryAlbumTests`). */
@RunWith(AndroidJUnit4::class)
class MemoryTextTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val us = Locale.US

    private fun memory(kind: MemoryKind, first: LocalDate = LocalDate.of(2025, 11, 20), last: LocalDate = first) =
        Memory("m", kind, first, last, cover = 1, items = listOf(1, 2))

    @Test
    fun yearsAgoUsePluralForms() {
        assertEquals("1 year ago", MemoryText.title(resources, memory(MemoryKind.YearsAgo(1)), us))
        assertEquals("3 years ago", MemoryText.title(resources, memory(MemoryKind.YearsAgo(3)), us))
    }

    @Test
    fun tripsAreTitledByTheirPlacesElseTheirDates() {
        assertEquals("Lisbon", MemoryText.title(resources, memory(MemoryKind.Trip(listOf("Lisbon"))), us))
        assertEquals(
            "Lisbon & Porto",
            MemoryText.title(resources, memory(MemoryKind.Trip(listOf("Lisbon", "Porto"))), us),
        )
        val undated = memory(MemoryKind.Trip(emptyList()), LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 24))
        assertEquals("Nov 22 – Nov 24, 2026", MemoryText.title(resources, undated, us))
        // The card does not repeat the date under a title that is the date.
        assertNull(MemoryText.dateLine(resources, undated, us))
    }

    @Test
    fun theYearInReview() {
        assertEquals("2025 in review", MemoryText.title(resources, memory(MemoryKind.YearRecap(2025)), us))
    }

    @Test
    fun datesOfADayARangeAndAcrossYears() {
        val day = LocalDate.of(2013, 11, 24)
        assertEquals("Nov 24, 2013", MemoryText.dates(resources, day, day, us))
        assertEquals("Nov 24, 2013 – Jan 2, 2014", MemoryText.dates(resources, day, LocalDate.of(2014, 1, 2), us))
        val placed = memory(MemoryKind.Trip(listOf("Lisbon")), day, day.plusDays(2))
        assertEquals("Nov 24 – Nov 26, 2013", MemoryText.dateLine(resources, placed, us))
    }

    @Test
    fun onThisDayIsSavedUnderItsDates() {
        val years = memory(MemoryKind.YearsAgo(1), LocalDate.of(2025, 11, 20), LocalDate.of(2025, 11, 26))
        assertEquals("Nov 20 – Nov 26, 2025", MemoryText.albumTitle(resources, years, us))
        assertEquals("2025 in review", MemoryText.albumTitle(resources, memory(MemoryKind.YearRecap(2025)), us))
    }
}
