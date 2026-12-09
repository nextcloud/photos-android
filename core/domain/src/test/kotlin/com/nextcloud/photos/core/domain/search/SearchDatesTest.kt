/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.util.Locale

/** Typed dates (SR-1), as iOS `SearchSuggestionsTests` dates. */
class SearchDatesTest {
    private val today = LocalDate.of(2026, 3, 15)

    private fun filters(query: String, locale: Locale = Locale.ENGLISH) = SearchDates.dateFilters(query, today, locale)

    @Test
    fun aYearIsThatYear() {
        assertEquals(
            listOf(SearchFilter.DateRange(LocalDate.of(2023, 1, 1), LocalDate.of(2024, 1, 1))),
            filters("2023"),
        )
    }

    @Test
    fun aYearInTheFutureOrWithOtherWordsIsNoDate() {
        assertEquals(emptyList<SearchFilter>(), filters("2027"))
        assertEquals(emptyList<SearchFilter>(), filters("lisbon 2024"))
        assertEquals(emptyList<SearchFilter>(), filters("img"))
    }

    @Test
    fun aMonthWithAYear() {
        val june = SearchDates.month(2023, Month.JUNE)
        assertEquals(listOf(june), filters("jun 2023"))
        assertEquals(listOf(june), filters("June 2023"))
        assertEquals(listOf(june), filters("2023 june"))
    }

    @Test
    fun aMonthAloneIsTheLastThreeThatHaveBegun() {
        assertEquals(
            listOf(2026, 2025, 2024).map { SearchDates.month(it, Month.MARCH) },
            filters("march"),
        )
        assertEquals(
            listOf(2025, 2024, 2023).map { SearchDates.month(it, Month.JUNE) },
            filters("june"),
        )
    }

    @Test
    fun monthNamesInTheUsersLanguageAndInEnglish() {
        assertEquals(listOf(SearchDates.month(2021, Month.MARCH)), filters("März 2021", Locale.GERMAN))
        assertEquals(listOf(SearchDates.month(2021, Month.MARCH)), filters("marz 2021", Locale.GERMAN))
        assertEquals(listOf(SearchDates.month(2021, Month.MAY)), filters("may 2021", Locale.GERMAN))
    }

    @Test
    fun shortWordsAreNoMonth() {
        assertEquals(emptyList<SearchFilter>(), filters("ma 2021"))
    }

    @Test
    fun labels() {
        assertEquals("2019", SearchDates.label(SearchDates.year(2019), Locale.ENGLISH))
        assertEquals("June 2023", SearchDates.label(SearchDates.month(2023, Month.JUNE), Locale.ENGLISH))
        assertEquals("Juni 2023", SearchDates.label(SearchDates.month(2023, Month.JUNE), Locale.GERMAN))
        val days = SearchFilter.DateRange(LocalDate.of(2021, 3, 3), LocalDate.of(2021, 3, 6))
        assertEquals("Mar 3, 2021 – Mar 5, 2021", SearchDates.label(days, Locale.US))
    }

    @Test
    fun shiftingMovesByTheRangesUnitAndNotIntoTheFuture() {
        assertEquals(SearchDates.year(2018), SearchDates.shifted(SearchDates.year(2019), -1, today))
        assertEquals(SearchDates.year(2026), SearchDates.shifted(SearchDates.year(2025), 1, today))
        assertNull(SearchDates.shifted(SearchDates.year(2026), 1, today))
        assertEquals(
            SearchDates.month(2023, Month.JANUARY),
            SearchDates.shifted(SearchDates.month(2022, Month.DECEMBER), 1, today),
        )
        val week = SearchFilter.DateRange(LocalDate.of(2025, 1, 6), LocalDate.of(2025, 1, 13))
        assertEquals(
            SearchFilter.DateRange(LocalDate.of(2024, 12, 30), LocalDate.of(2025, 1, 6)),
            SearchDates.shifted(week, -1, today),
        )
        val days = SearchFilter.DateRange(LocalDate.of(2024, 12, 24), LocalDate.of(2024, 12, 27))
        assertEquals(
            SearchFilter.DateRange(LocalDate.of(2023, 12, 24), LocalDate.of(2023, 12, 27)),
            SearchDates.shifted(days, -1, today),
        )
    }
}
