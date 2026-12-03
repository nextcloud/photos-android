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

        Grouping.MONTH -> month.format(YearMonth.of(section.year, section.month ?: 1)).replaceFirstChar {
            it.titlecase(locale)
        }

        Grouping.DAY -> dayLabel(checkNotNull(section.day))
    }

    private fun dayLabel(day: LocalDate): String {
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
