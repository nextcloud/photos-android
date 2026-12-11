/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** One week's prompt: its theme (by id, as iOS) and the week, from its first day to the last. */
data class WeeklyPrompt(val theme: String, val start: LocalDate, val index: Int) {
    /** The last day of the week. */
    val end: LocalDate get() = start.plusDays(DAYS_IN_WEEK - 1)

    fun contains(day: LocalDate): Boolean = !day.isBefore(start) && !day.isAfter(end)

    private companion object {
        const val DAYS_IN_WEEK = 7L
    }
}

/**
 * The weekly photo prompts (SPEC §8, ported from photos-apple `WeeklyPrompts`, §16.7.3): 52 built-in themes, the
 * same for everyone in the same week (counted from the week of 3 January 2024 in the user's calendar, whose first
 * weekday follows the region), so a family can play along without any server.
 */
object WeeklyPrompts {
    private val EPOCH_DAY: LocalDate = LocalDate.of(2024, 1, 3)
    private const val DAYS_IN_WEEK = 7L
    private const val REMINDER_DAY = 5L
    private const val MINUTES_IN_HOUR = 60

    /** The reminder's time: 10:00 (minutes after midnight). */
    const val REMINDER_TIME = 10 * 60

    /** How many past weeks the history shows at most. */
    const val HISTORY_LIMIT = 52

    /** The theme ids (iOS's) in the order the weeks take them: colours, light, subjects and techniques take turns. */
    val THEMES: List<String> = listOf(
        "reflections",
        "something-blue",
        "hands",
        "morning-light",
        "doors",
        "something-you-made",
        "shadows",
        "red",
        "close-up",
        "through-a-window",
        "patterns",
        "a-small-joy",
        "green",
        "symmetry",
        "home",
        "motion",
        "textures",
        "yellow",
        "look-up",
        "something-old",
        "silhouettes",
        "street-life",
        "circles",
        "water",
        "the-view-from-here",
        "orange",
        "stairs",
        "breakfast",
        "leading-lines",
        "tiny-things",
        "black-and-white",
        "signs",
        "sky",
        "from-above",
        "flowers",
        "night",
        "something-new",
        "frame-in-a-frame",
        "animals",
        "pink",
        "wheels",
        "contrast",
        "self-portrait",
        "books",
        "golden-hour",
        "curves",
        "weather",
        "numbers",
        "white",
        "music",
        "minimal",
        "together",
    )

    /** The first day of the week [day] is in, weeks starting on [firstDay]. */
    fun weekStart(day: LocalDate, firstDay: DayOfWeek): LocalDate = day.with(TemporalAdjusters.previousOrSame(firstDay))

    /** The number of weeks between the epoch week and the week of [day]. */
    fun weekIndex(day: LocalDate, firstDay: DayOfWeek): Int {
        val days = ChronoUnit.DAYS.between(weekStart(EPOCH_DAY, firstDay), weekStart(day, firstDay))
        return Math.floorDiv(days, DAYS_IN_WEEK).toInt()
    }

    /** The prompt of the week [day] is in. */
    fun prompt(day: LocalDate, firstDay: DayOfWeek): WeeklyPrompt {
        val index = weekIndex(day, firstDay)
        return WeeklyPrompt(THEMES[Math.floorMod(index, THEMES.size)], weekStart(day, firstDay), index)
    }

    /** The prompts of the weeks before this one, newest first, back to the week of [since] (at most [limit]). */
    fun history(
        since: LocalDate,
        today: LocalDate,
        firstDay: DayOfWeek,
        limit: Int = HISTORY_LIMIT,
    ): List<WeeklyPrompt> {
        val current = prompt(today, firstDay)
        val first = weekIndex(since, firstDay)
        val result = mutableListOf<WeeklyPrompt>()
        var start = current.start
        while (result.size < limit) {
            val previous = prompt(start.minusDays(1), firstDay)
            if (previous.index < first || previous.index >= current.index) break
            result += previous
            start = previous.start
        }
        return result
    }

    /** When a week's reminder goes out: its sixth day at [minutes] (Saturday at 10:00 where weeks start on Monday). */
    fun reminderTime(prompt: WeeklyPrompt, minutes: Int = REMINDER_TIME): LocalDateTime =
        prompt.start.plusDays(REMINDER_DAY).atTime(LocalTime.of(minutes / MINUTES_IN_HOUR, minutes % MINUTES_IN_HOUR))

    /**
     * The next reminder from [now]: this week's when it is still ahead and nothing was added to the week yet
     * ([currentWeekDone]), else next week's.
     */
    fun nextReminder(
        now: LocalDateTime,
        firstDay: DayOfWeek,
        currentWeekDone: Boolean,
    ): Pair<WeeklyPrompt, LocalDateTime> {
        val current = prompt(now.toLocalDate(), firstDay)
        val time = reminderTime(current)
        if (time.isAfter(now) && !currentWeekDone) return current to time
        val next = prompt(current.start.plusDays(DAYS_IN_WEEK), firstDay)
        return next to reminderTime(next)
    }
}
