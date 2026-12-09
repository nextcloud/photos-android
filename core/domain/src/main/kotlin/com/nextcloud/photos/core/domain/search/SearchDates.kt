/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Typed years and months as date chips (SR-1, as iOS `SearchSuggestions.dateFilters`): "2023" is that year, "jun 2023"
 * or "june 2023" that month, "june" alone the last three Junes that have begun. Month names in the user's language and
 * in English.
 */
object SearchDates {
    private const val FIRST_YEAR = 1900
    private const val MIN_MONTH_WORD = 3
    private const val MONTHS_WITHOUT_YEAR = 3
    private const val DAYS_IN_WEEK = 7L

    fun dateFilters(query: String, today: LocalDate, locale: Locale): List<SearchFilter.DateRange> {
        val words = query.lowercase(locale).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val year = words.mapNotNull { it.toIntOrNull() }.firstOrNull { it in FIRST_YEAR..today.year }
        val monthWord = words.firstOrNull { it.toIntOrNull() == null }
        val month = monthWord?.takeIf { it.length >= MIN_MONTH_WORD }?.let { month(it, locale) }
        return when {
            month != null && year != null -> listOf(month(year, month))

            month != null -> {
                val firstYear = if (month <= today.month) today.year else today.year - 1
                (0 until MONTHS_WITHOUT_YEAR).map { month(firstYear - it, month) }
            }

            year != null && words.size == 1 -> listOf(year(year))

            else -> emptyList()
        }
    }

    fun year(year: Int) = SearchFilter.DateRange(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))

    fun month(year: Int, month: Month): SearchFilter.DateRange {
        val start = LocalDate.of(year, month, 1)
        return SearchFilter.DateRange(start, start.plusMonths(1))
    }

    /** The month whose name starts with [word], in [locale] or English ("jun", "juni", "June", "mär"). */
    fun month(word: String, locale: Locale): Month? {
        val folded = SearchText.fold(word).removeSuffix(".")
        return listOf(locale, Locale.ENGLISH).firstNotNullOfOrNull { language ->
            Month.entries.firstOrNull { month ->
                listOf(TextStyle.FULL, TextStyle.FULL_STANDALONE, TextStyle.SHORT, TextStyle.SHORT_STANDALONE).any {
                    val name = SearchText.fold(month.getDisplayName(it, language)).removeSuffix(".")
                    name.startsWith(folded)
                }
            }
        }
    }

    /** A label for a range: a year ("2019"), a month ("June 2023") or its first and last day. */
    fun label(range: SearchFilter.DateRange, locale: Locale): String {
        val start = range.start
        val end = range.endExclusive
        return when {
            start.dayOfYear == 1 && end == start.plusYears(1) -> start.year.toString()

            start.dayOfYear == 1 && end.dayOfYear == 1 && end.year > start.year -> "${start.year} – ${end.year - 1}"

            start.dayOfMonth == 1 && end == start.plusMonths(1) ->
                DateTimeFormatter.ofPattern("MMMM yyyy", locale).format(start)
                    .replaceFirstChar { it.titlecase(locale) }

            else -> {
                val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                val last = end.minusDays(1)
                if (last == start) format.format(start) else "${format.format(start)} – ${format.format(last)}"
            }
        }
    }

    /**
     * The period before ([step] -1) or after (+1) (iOS `SearchDates.shifted`): years by their number of years, a
     * month by a month, a week by a week, anything else by a year. Null when it would start in the future.
     */
    fun shifted(range: SearchFilter.DateRange, step: Int, today: LocalDate): SearchFilter.DateRange? {
        val start = range.start
        val end = range.endExclusive
        val years = ChronoUnit.YEARS.between(start, end)
        val shifted = when {
            start.dayOfYear == 1 && years > 0 && end == start.plusYears(years) ->
                SearchFilter.DateRange(start.plusYears(step * years), end.plusYears(step * years))

            start.dayOfMonth == 1 && end == start.plusMonths(1) ->
                SearchFilter.DateRange(start.plusMonths(step.toLong()), end.plusMonths(step.toLong()))

            ChronoUnit.DAYS.between(start, end) == DAYS_IN_WEEK ->
                SearchFilter.DateRange(start.plusWeeks(step.toLong()), end.plusWeeks(step.toLong()))

            else -> SearchFilter.DateRange(start.plusYears(step.toLong()), end.plusYears(step.toLong()))
        }
        return shifted.takeIf { !it.start.isAfter(today) }
    }
}
