/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Dates in the words of a sentence (iOS `SearchDates.match`, SPEC §16.2): years, "2018-2020", "2018 to 2020",
 * "between June 2020 and March 2021", "since 2020", decades ("90s", "1980s"), months with or without a year (without:
 * the last one that has begun), "3 March 2021", "March 3rd", "2021-03-03", "2021-03", seasons ("summer 2019", "last
 * summer" = the last one that is over, "this summer"; winter 2019 = December 2019 to February 2020; the other way round
 * in the southern hemisphere), holidays (Christmas, Christmas Eve, New Year's Eve/Day, Halloween, Valentine's Day,
 * Easter = Good Friday to Easter Monday), today, yesterday, this/last week, weekend, month and year, "last June", "3
 * years ago", "last 10 days" and "recently" (30 days).
 *
 * The words are folded ([SearchText.fold]); month names count in the user's language and in English.
 */
// One small reader per form of date; each bails out at the first word that does not fit.
@Suppress("TooManyFunctions", "ReturnCount", "CyclomaticComplexMethod")
object DatePhrases {
    /** A date found at a word: the chip and how many words it took. */
    data class Match(val filter: SearchFilter.DateRange, val length: Int)

    /** Where and when the words are read. */
    data class Context(val today: LocalDate, val locale: Locale = Locale.getDefault())

    private const val FIRST_YEAR = 1900
    private const val CENTURY = 100
    private const val DECADE = 10
    private const val TWENTIETH = 1900
    private const val TWENTY_FIRST = 2000
    private const val MIN_MONTH_WORD = 3
    private const val LAST_DAY = 31
    private const val RECENT_DAYS = 30L
    private const val SEASON_MONTHS = 3L
    private const val WEEK_DAYS = 7L
    private const val WEEKEND_DAYS = 2L
    private const val CHRISTMAS_EVE = 24
    private const val CHRISTMAS_DAYS = 3L
    private const val HALLOWEEN = 31
    private const val VALENTINE = 14
    private const val GOOD_FRIDAY = -2L
    private const val EASTER_DAYS = 4L
    private const val ISO_YEAR = 4
    private const val THREE_WORDS = 3
    private val numberWords = listOf(
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    )
    private val rangeWords = setOf("-", "to", "until", "till", "through", "thru")
    private val ordinal = Regex("^(\\d{1,2})(st|nd|rd|th|\\.)?$")
    private val isoDay = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val isoMonth = Regex("^(\\d{4})-(\\d{2})$")
    private val yearSpan = Regex("^(\\d{4})-(\\d{4})$")
    private val decade = Regex("^'?(\\d{2}|\\d{4})s$")

    /** Countries where summer is from December to February. */
    private val southern =
        setOf("AU", "NZ", "ZA", "AR", "CL", "UY", "PY", "BR", "BO", "PE", "NA", "BW", "ZW", "LS", "SZ")

    /** The longest date at [index] of [words], or null. */
    fun match(words: List<String>, index: Int, context: Context): Match? {
        if (index !in words.indices) return null
        val readers = listOf(
            ::between, ::since, ::yearRange, ::relative, ::ago, ::lastDays, ::season, ::holiday, ::isoDate, ::decadeOf,
            ::dayMonth, ::monthDay, ::monthYear, ::year,
        )
        return readers.mapNotNull { it(words, index, context) }
            .filter { !it.filter.start.isAfter(context.today) }
            .maxByOrNull { it.length }
    }

    /** "3", "three", "a" (one): numbers for "3 years ago". */
    fun number(word: String): Int? = word.toIntOrNull()
        ?: numberWords.indexOf(word).takeIf { it >= 0 }?.plus(1)
        ?: 1.takeIf { word == "a" || word == "an" }

    // MARK: Years

    private fun yearOf(word: String?, context: Context): Int? =
        word?.takeIf { it.length == ISO_YEAR }?.toIntOrNull()?.takeIf { it in FIRST_YEAR..context.today.year }

    private fun year(words: List<String>, index: Int, context: Context): Match? =
        yearOf(words[index], context)?.let { Match(SearchDates.year(it), 1) }

    /** "2018-2020", "2018 to 2020", "from 2020 to 2018". */
    private fun yearRange(words: List<String>, index: Int, context: Context): Match? {
        yearSpan.matchEntire(words[index])?.let { span ->
            val (first, last) = span.destructured
            return years(first.toInt(), last.toInt(), context)?.let { Match(it, 1) }
        }
        val from = if (words[index] == "from") 1 else 0
        val first = yearOf(words.getOrNull(index + from), context) ?: return null
        if (words.getOrNull(index + from + 1) !in rangeWords) return null
        val last = yearOf(words.getOrNull(index + from + 2), context) ?: return null
        return years(first, last, context)?.let { Match(it, from + THREE_WORDS) }
    }

    private fun years(first: Int, last: Int, context: Context): SearchFilter.DateRange? {
        val (from, to) = minOf(first, last) to maxOf(first, last)
        if (from < FIRST_YEAR || from > context.today.year) return null
        return SearchFilter.DateRange(LocalDate.of(from, 1, 1), LocalDate.of(to + 1, 1, 1))
    }

    /** "90s", "1980s", "'90s". */
    private fun decadeOf(words: List<String>, index: Int, context: Context): Match? {
        val digits = decade.matchEntire(words[index])?.groupValues?.get(1)?.toInt() ?: return null
        val start = when {
            digits >= CENTURY -> digits.takeIf { it % DECADE == 0 }
            digits % DECADE != 0 -> null
            TWENTY_FIRST + digits <= context.today.year -> TWENTY_FIRST + digits
            else -> TWENTIETH + digits
        } ?: return null
        return Match(SearchFilter.DateRange(LocalDate.of(start, 1, 1), LocalDate.of(start + DECADE, 1, 1)), 1)
    }

    // MARK: Months and days

    /** The month a word names, in the user's language or English ("jun", "june", "märz"). */
    private fun monthOf(word: String?, context: Context): Month? = word?.takeIf {
        it.length >= MIN_MONTH_WORD && it.toIntOrNull() == null
    }?.let { SearchDates.month(it, context.locale) }

    private fun dayOf(word: String?): Int? =
        word?.let { ordinal.matchEntire(it) }?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..LAST_DAY }

    /** The last month of that name that has begun. */
    private fun lastBegun(month: Month, context: Context): Int =
        if (month <= context.today.month) context.today.year else context.today.year - 1

    /** "june 2023", "june of 2023", "june". */
    private fun monthYear(words: List<String>, index: Int, context: Context): Match? {
        val month = monthOf(words[index], context) ?: return null
        val of = if (words.getOrNull(index + 1) == "of") 1 else 0
        val year = yearOf(words.getOrNull(index + 1 + of), context)
        return if (year != null) {
            Match(SearchDates.month(year, month), 2 + of)
        } else {
            Match(SearchDates.month(lastBegun(month, context), month), 1)
        }
    }

    /** "3 march 2021", "3rd of march", "3. märz 2021". */
    private fun dayMonth(words: List<String>, index: Int, context: Context): Match? {
        val day = dayOf(words[index]) ?: return null
        val of = if (words.getOrNull(index + 1) == "of") 1 else 0
        val month = monthOf(words.getOrNull(index + 1 + of), context) ?: return null
        val year = yearOf(words.getOrNull(index + 2 + of), context)
        return dayMatch(day, month, year, context, 2 + of + if (year != null) 1 else 0)
    }

    /** "march 3rd 2021", "march 3". */
    private fun monthDay(words: List<String>, index: Int, context: Context): Match? {
        val month = monthOf(words[index], context) ?: return null
        val day = dayOf(words.getOrNull(index + 1)) ?: return null
        val year = yearOf(words.getOrNull(index + 2), context)
        return dayMatch(day, month, year, context, 2 + if (year != null) 1 else 0)
    }

    private fun dayMatch(day: Int, month: Month, year: Int?, context: Context, length: Int): Match? {
        val inYear = year ?: lastBegunDay(day, month, context)
        val date = runCatching { LocalDate.of(inYear, month, day) }.getOrNull() ?: return null
        return Match(SearchFilter.DateRange(date, date.plusDays(1)), length)
    }

    private fun lastBegunDay(day: Int, month: Month, context: Context): Int {
        val thisYear = runCatching { LocalDate.of(context.today.year, month, day) }.getOrNull()
        return if (thisYear != null && !thisYear.isAfter(context.today)) context.today.year else context.today.year - 1
    }

    /** "2021-03-03", "2021-03". */
    private fun isoDate(words: List<String>, index: Int, context: Context): Match? {
        val word = words[index]
        isoDay.matchEntire(word)?.destructured?.let { (year, month, day) ->
            val date = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
                ?: return null
            return Match(SearchFilter.DateRange(date, date.plusDays(1)), 1)
        }
        isoMonth.matchEntire(word)?.destructured?.let { (year, month) ->
            val number = month.toInt()
            if (number !in 1..Month.entries.size || yearOf(year, context) == null) return null
            return Match(SearchDates.month(year.toInt(), Month.of(number)), 1)
        }
        return null
    }

    // MARK: Ranges

    /** "between june 2020 and march 2021", "between 2018 and 2020". */
    private fun between(words: List<String>, index: Int, context: Context): Match? {
        if (words[index] != "between") return null
        val first = single(words, index + 1, context) ?: return null
        if (words.getOrNull(index + 1 + first.length) != "and") return null
        val second = single(words, index + 2 + first.length, context) ?: return null
        return Match(union(first.filter, second.filter), 2 + first.length + second.length)
    }

    /** "since 2020", "since june 2023", "after 2019": from then until today. */
    private fun since(words: List<String>, index: Int, context: Context): Match? {
        if (words[index] != "since" && words[index] != "after") return null
        val from = single(words, index + 1, context) ?: return null
        val start = if (words[index] == "since") from.filter.start else from.filter.endExclusive
        if (start.isAfter(context.today)) return null
        return Match(SearchFilter.DateRange(start, context.today.plusDays(1)), 1 + from.length)
    }

    private fun single(words: List<String>, index: Int, context: Context): Match? {
        if (index !in words.indices) return null
        return listOfNotNull(
            dayMonth(words, index, context),
            monthDay(words, index, context),
            monthYear(words, index, context),
            isoDate(words, index, context),
            year(words, index, context),
        ).maxByOrNull { it.length }
    }

    private fun union(a: SearchFilter.DateRange, b: SearchFilter.DateRange) = SearchFilter.DateRange(
        minOf(a.start, b.start),
        maxOf(a.endExclusive, b.endExclusive),
    )

    // MARK: Relative

    /** today, yesterday, this/last week, weekend, month, year; "last june". */
    private fun relative(words: List<String>, index: Int, context: Context): Match? {
        val today = context.today
        when (words[index]) {
            "today" -> return Match(SearchFilter.DateRange(today, today.plusDays(1)), 1)

            "yesterday" -> return Match(SearchFilter.DateRange(today.minusDays(1), today), 1)

            "recently", "recent" -> return Match(
                SearchFilter.DateRange(today.minusDays(RECENT_DAYS), today.plusDays(1)),
                1,
            )

            "weekend" -> return weekend(context, last = true)?.let { Match(it, 1) }
        }
        val which = words[index]
        if (which != "this" && which != "last") return null
        val last = which == "last"
        val unit = words.getOrNull(index + 1) ?: return null
        val range = when (unit) {
            "week" -> week(context, if (last) 1 else 0)

            "weekend" -> weekend(context, last)

            "month" -> today.withDayOfMonth(1).minusMonths(if (last) 1 else 0).let {
                SearchFilter.DateRange(it, it.plusMonths(1))
            }

            "year" -> SearchDates.year(today.year - if (last) 1 else 0)

            else -> monthOf(unit, context)?.let { month ->
                if (last) SearchDates.month(lastBegun(month, context), month) else SearchDates.month(today.year, month)
            }
        } ?: return null
        return Match(range, 2)
    }

    private fun weekStart(context: Context): LocalDate {
        val first = WeekFields.of(context.locale).firstDayOfWeek
        return context.today.with(TemporalAdjusters.previousOrSame(first))
    }

    private fun week(context: Context, back: Long): SearchFilter.DateRange {
        val start = weekStart(context).minusWeeks(back)
        return SearchFilter.DateRange(start, start.plusDays(WEEK_DAYS))
    }

    /** The last weekend that is over, or this week's (null while it is still ahead). */
    private fun weekend(context: Context, last: Boolean): SearchFilter.DateRange? {
        val today = context.today
        val saturday = if (last) {
            today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY)).minusDays(1)
        } else {
            today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)).takeIf {
                today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY
            } ?: return null
        }
        return SearchFilter.DateRange(saturday, saturday.plusDays(WEEKEND_DAYS))
    }

    /** "3 years ago", "two months ago", "a week ago". */
    private fun ago(words: List<String>, index: Int, context: Context): Match? {
        val count = number(words[index])?.toLong() ?: return null
        if (words.getOrNull(index + 2) != "ago") return null
        val today = context.today
        val range = when (words.getOrNull(index + 1)?.removeSuffix("s")) {
            "year" -> SearchDates.year(today.year - count.toInt())
            "month" -> today.withDayOfMonth(1).minusMonths(count).let { SearchFilter.DateRange(it, it.plusMonths(1)) }
            "week" -> week(context, count)
            "day" -> today.minusDays(count).let { SearchFilter.DateRange(it, it.plusDays(1)) }
            else -> null
        } ?: return null
        return Match(range, THREE_WORDS)
    }

    /** "last 10 days", "past 2 weeks", "last 3 months": up to today. */
    private fun lastDays(words: List<String>, index: Int, context: Context): Match? {
        if (words[index] != "last" && words[index] != "past") return null
        val count = number(words.getOrNull(index + 1) ?: return null)?.toLong() ?: return null
        val today = context.today
        val start = when (words.getOrNull(index + 2)?.removeSuffix("s")) {
            "day" -> today.minusDays(count - 1)
            "week" -> today.minusWeeks(count).plusDays(1)
            "month" -> today.minusMonths(count).plusDays(1)
            "year" -> today.minusYears(count).plusDays(1)
            else -> return null
        }
        return Match(SearchFilter.DateRange(start, today.plusDays(1)), THREE_WORDS)
    }

    // MARK: Seasons and holidays

    private enum class Season(val words: Set<String>, val northStart: Month) {
        SPRING(setOf("spring"), Month.MARCH),
        SUMMER(setOf("summer"), Month.JUNE),
        AUTUMN(setOf("autumn", "fall"), Month.SEPTEMBER),
        WINTER(setOf("winter"), Month.DECEMBER),
    }

    /** "summer 2019", "summer of 2019", "last summer" (the last one that is over), "this summer", "summer". */
    private fun season(words: List<String>, index: Int, context: Context): Match? {
        val which = words[index].takeIf { it == "last" || it == "this" }
        val at = index + if (which != null) 1 else 0
        val season = Season.entries.firstOrNull { words.getOrNull(at) in it.words } ?: return null
        val of = if (words.getOrNull(at + 1) == "of") 1 else 0
        val year = if (which == null) yearOf(words.getOrNull(at + 1 + of), context) else null
        val today = context.today
        val range = when {
            year != null -> seasonOf(season, year, context)

            which == "this" -> seasonOf(season, today.year, context)

            which == "last" -> (0..2).map { seasonOf(season, today.year - it, context) }
                .firstOrNull { !it.endExclusive.isAfter(today) }

            else -> (0..1).map { seasonOf(season, today.year - it, context) }.firstOrNull { !it.start.isAfter(today) }
        } ?: return null
        val length = (at - index) + 1 + if (year != null) 1 + of else 0
        return Match(range, length)
    }

    private fun seasonOf(season: Season, year: Int, context: Context): SearchFilter.DateRange {
        val south = context.locale.country.uppercase(Locale.ROOT) in southern
        val start = LocalDate.of(year, season.northStart, 1).let { if (south) it.plusMonths(SEASON_MONTHS * 2) else it }
        // Winter 2019 (north) and summer 2019 (south) begin in December 2019.
        val begin = if (start.year > year) start.minusYears(1) else start
        return SearchFilter.DateRange(begin, begin.plusMonths(SEASON_MONTHS))
    }

    /** Christmas (24–26 December), Christmas Eve, New Year's Eve/Day, Halloween, Valentine's Day, Easter. */
    private fun holiday(words: List<String>, index: Int, context: Context): Match? {
        val (days, length) = holidayAt(words, index) ?: return null
        val of = if (words.getOrNull(index + length) == "of") 1 else 0
        val year = yearOf(words.getOrNull(index + length + of), context)
        val range = if (year != null) {
            days(year)
        } else {
            (0..1).map { days(context.today.year - it) }.firstOrNull { !it.start.isAfter(context.today) } ?: return null
        }
        return Match(range, length + if (year != null) 1 + of else 0)
    }

    private fun holidayAt(words: List<String>, index: Int): Pair<(Int) -> SearchFilter.DateRange, Int>? {
        val first = words[index].removeSuffix("'s").removeSuffix("s")
        val second = words.getOrNull(index + 1)?.removeSuffix("'s")?.removeSuffix("s")
        val third = words.getOrNull(index + 2)
        return when {
            first == "christma" && second == "eve" -> days(Month.DECEMBER, CHRISTMAS_EVE, 1) to 2
            first == "christma" || first == "xma" -> days(Month.DECEMBER, CHRISTMAS_EVE, CHRISTMAS_DAYS) to 1
            first == "new" && second == "year" && third == "eve" -> days(Month.DECEMBER, LAST_DAY, 1) to THREE_WORDS
            first == "new" && second == "year" && third == "day" -> days(Month.JANUARY, 1, 1) to THREE_WORDS
            first == "halloween" -> days(Month.OCTOBER, HALLOWEEN, 1) to 1
            first == "valentine" && words.getOrNull(index + 1) == "day" -> days(Month.FEBRUARY, VALENTINE, 1) to 2
            first == "valentine" -> days(Month.FEBRUARY, VALENTINE, 1) to 1
            first == "easter" -> ::easterDays to 1
            else -> null
        }
    }

    private fun days(month: Month, day: Int, count: Long): (Int) -> SearchFilter.DateRange = { year ->
        val start = LocalDate.of(year, month, day)
        SearchFilter.DateRange(start, start.plusDays(count))
    }

    /** Good Friday to Easter Monday. */
    private fun easterDays(year: Int): SearchFilter.DateRange {
        val sunday = easter(year)
        return SearchFilter.DateRange(sunday.plusDays(GOOD_FRIDAY), sunday.plusDays(GOOD_FRIDAY + EASTER_DAYS))
    }

    /** Easter Sunday in the Gregorian calendar (the anonymous Gregorian algorithm). */
    @Suppress("MagicNumber") // the algorithm's own constants
    fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }
}
