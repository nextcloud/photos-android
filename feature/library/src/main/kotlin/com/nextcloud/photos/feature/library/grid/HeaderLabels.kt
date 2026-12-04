/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSection
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** Section header texts (SPEC §6.4): "Today", "Yesterday", weekday names within the last week, else the date. */
class HeaderLabels(private val today: () -> LocalDate, private val locale: Locale, private val words: Words) {

    /** Translated words, from strings.xml. */
    data class Words(val today: String, val yesterday: String)

    private val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    private val month = DateTimeFormatter.ofPattern("LLLL yyyy", locale)

    fun label(section: TimelineSection, grouping: Grouping): String = when (grouping) {
        Grouping.YEAR -> section.year.toString()
        Grouping.MONTH -> month(YearMonth.of(section.year, section.month ?: 1))
        Grouping.DAY -> day(checkNotNull(section.day))
    }

    /**
     * The header of [section] as it was grouped. Not from the column count: right after a pinch across 5 ↔ 6 columns
     * the list of the other grouping still shows for a moment, and a month has no day to name.
     */
    fun label(section: TimelineSection): String = label(
        section,
        when {
            section.day != null -> Grouping.DAY
            section.month != null -> Grouping.MONTH
            else -> Grouping.YEAR
        },
    )

    /** "June 2025". */
    fun month(value: YearMonth): String = month.format(value).replaceFirstChar { it.titlecase(locale) }

    /** "Today", "Yesterday", a weekday name within the last week, else the full date. */
    fun day(day: LocalDate): String {
        val now = today()
        return when {
            day == now -> words.today

            day == now.minusDays(1) -> words.yesterday

            day.isAfter(now.minusDays(DAYS_WITH_WEEKDAY_NAME)) && day.isBefore(now) ->
                day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)

            else -> fullDate.format(day)
        }
    }

    private companion object {
        const val DAYS_WITH_WEEKDAY_NAME = 7L
    }
}
