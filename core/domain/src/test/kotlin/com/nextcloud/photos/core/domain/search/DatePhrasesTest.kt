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
import java.util.Locale

/** Dates in many forms (iOS `NaturalSearchTests.datesInManyForms`). */
class DatePhrasesTest {
    /** Wednesday, 25 November 2026; weeks start on Monday in the UK. */
    private val context = DatePhrases.Context(LocalDate.of(2026, 11, 25), Locale.UK)

    private fun date(text: String, context: DatePhrases.Context = this.context): SearchFilter.DateRange? {
        val words = NaturalSearch.tokens(text).map(SearchText::fold)
        val match = DatePhrases.match(words, 0, context) ?: return null
        return match.filter.takeIf { match.length == words.size }
    }

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day)

    private fun range(from: LocalDate, until: LocalDate) = SearchFilter.DateRange(from, until)

    @Test
    fun datesInManyForms() {
        val cases = listOf(
            "2019" to range(day(2019, 1, 1), day(2020, 1, 1)),
            "june 2023" to range(day(2023, 6, 1), day(2023, 7, 1)),
            "jun 2023" to range(day(2023, 6, 1), day(2023, 7, 1)),
            "june of 2023" to range(day(2023, 6, 1), day(2023, 7, 1)),
            "december" to range(day(2025, 12, 1), day(2026, 1, 1)),
            "march" to range(day(2026, 3, 1), day(2026, 4, 1)),
            "3 march 2021" to range(day(2021, 3, 3), day(2021, 3, 4)),
            "3rd of march 2021" to range(day(2021, 3, 3), day(2021, 3, 4)),
            "march 3rd 2021" to range(day(2021, 3, 3), day(2021, 3, 4)),
            "2021-03-03" to range(day(2021, 3, 3), day(2021, 3, 4)),
            "2021-03" to range(day(2021, 3, 1), day(2021, 4, 1)),
            "summer 2019" to range(day(2019, 6, 1), day(2019, 9, 1)),
            "winter 2019" to range(day(2019, 12, 1), day(2020, 3, 1)),
            "last summer" to range(day(2026, 6, 1), day(2026, 9, 1)),
            "last autumn" to range(day(2025, 9, 1), day(2025, 12, 1)),
            "this autumn" to range(day(2026, 9, 1), day(2026, 12, 1)),
            "christmas 2022" to range(day(2022, 12, 24), day(2022, 12, 27)),
            "christmas" to range(day(2025, 12, 24), day(2025, 12, 27)),
            "new year's eve 2020" to range(day(2020, 12, 31), day(2021, 1, 1)),
            "easter 2019" to range(day(2019, 4, 19), day(2019, 4, 23)),
            "halloween" to range(day(2026, 10, 31), day(2026, 11, 1)),
            "90s" to range(day(1990, 1, 1), day(2000, 1, 1)),
            "1980s" to range(day(1980, 1, 1), day(1990, 1, 1)),
            "2018-2020" to range(day(2018, 1, 1), day(2021, 1, 1)),
            "2018 to 2020" to range(day(2018, 1, 1), day(2021, 1, 1)),
            "from 2020 to 2018" to range(day(2018, 1, 1), day(2021, 1, 1)),
            "between june 2020 and march 2021" to range(day(2020, 6, 1), day(2021, 4, 1)),
            "since 2025" to range(day(2025, 1, 1), day(2026, 11, 26)),
            "today" to range(day(2026, 11, 25), day(2026, 11, 26)),
            "yesterday" to range(day(2026, 11, 24), day(2026, 11, 25)),
            "last week" to range(day(2026, 11, 16), day(2026, 11, 23)),
            "last weekend" to range(day(2026, 11, 21), day(2026, 11, 23)),
            "last month" to range(day(2026, 10, 1), day(2026, 11, 1)),
            "this year" to range(day(2026, 1, 1), day(2027, 1, 1)),
            "last year" to range(day(2025, 1, 1), day(2026, 1, 1)),
            "last june" to range(day(2026, 6, 1), day(2026, 7, 1)),
            "3 years ago" to range(day(2023, 1, 1), day(2024, 1, 1)),
            "two months ago" to range(day(2026, 9, 1), day(2026, 10, 1)),
            "last 10 days" to range(day(2026, 11, 16), day(2026, 11, 26)),
            "recently" to range(day(2026, 10, 26), day(2026, 11, 26)),
        )
        for ((text, expected) in cases) assertEquals(text, expected, date(text))
    }

    @Test
    fun notDates() {
        assertNull(date("1234"))
        assertNull(date("2031"))
        assertNull(date("2021-13-01"))
        assertNull(date("31 february 2021"))
        assertNull(date("marathon"))
    }

    @Test
    fun seasonsAreTheOtherWayRoundInTheSouth() {
        val sydney = context.copy(locale = Locale.forLanguageTag("en-AU"))
        assertEquals(range(day(2019, 12, 1), day(2020, 3, 1)), date("summer 2019", sydney))
    }

    @Test
    fun monthNamesOfTheUsersLanguageToo() {
        val german = context.copy(locale = Locale.GERMANY)
        assertEquals(range(day(2021, 3, 1), day(2021, 4, 1)), date("März 2021", german))
        assertEquals(range(day(2021, 3, 1), day(2021, 4, 1)), date("march 2021", german))
    }

    @Test
    fun yearRangesReadAsYears() {
        assertEquals("2018 – 2020", SearchDates.label(range(day(2018, 1, 1), day(2021, 1, 1)), Locale.UK))
        assertEquals(day(2019, 4, 21), DatePhrases.easter(2019))
    }
}
