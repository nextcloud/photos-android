/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** The weekly photo prompts (SPEC §8, as photos-apple `WeeklyPromptTests`). */
class WeeklyPromptsTest {
    private val monday = DayOfWeek.MONDAY

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day)

    @Test
    fun everyDayOfAWeekHasTheSamePrompt() {
        val start = day(2026, 11, 23)
        val prompt = WeeklyPrompts.prompt(start, monday)
        (0L until 7L).forEach { assertEquals(prompt, WeeklyPrompts.prompt(start.plusDays(it), monday)) }
        assertEquals(start, prompt.start)
        val next = WeeklyPrompts.prompt(day(2026, 11, 30), monday)
        assertEquals(prompt.index + 1, next.index)
        assertNotEquals(prompt.theme, next.theme)
    }

    @Test
    fun themesAreUniqueAndCycleThroughTheYear() {
        assertEquals(52, WeeklyPrompts.THEMES.size)
        assertEquals(52, WeeklyPrompts.THEMES.toSet().size)
        val first = WeeklyPrompts.prompt(day(2025, 3, 5), monday)
        assertEquals(first.theme, WeeklyPrompts.prompt(day(2025, 3, 5).plusDays(7 * 52), monday).theme)
        assertEquals(0, WeeklyPrompts.prompt(day(2024, 1, 3), monday).index)
        assertTrue("weeks before the epoch work too", WeeklyPrompts.prompt(day(2023, 6, 1), monday).index < 0)
        assertEquals("reflections", WeeklyPrompts.prompt(day(2024, 1, 3), monday).theme)
    }

    @Test
    fun weeksFollowTheRegionsFirstDay() {
        // Sunday 29 November 2026 ends a Monday week and starts a Sunday week.
        val sunday = day(2026, 11, 29)
        assertEquals(day(2026, 11, 23), WeeklyPrompts.prompt(sunday, monday).start)
        assertEquals(sunday, WeeklyPrompts.prompt(sunday, DayOfWeek.SUNDAY).start)
    }

    @Test
    fun historyGoesBackToWhenPromptsWereTurnedOn() {
        val now = day(2026, 11, 25)
        val history = WeeklyPrompts.history(day(2026, 11, 4), now, monday)
        val current = WeeklyPrompts.prompt(now, monday)
        assertEquals(listOf(current.index - 1, current.index - 2, current.index - 3), history.map { it.index })
        assertTrue("the current week is not history", WeeklyPrompts.history(now, now, monday).isEmpty())
        assertEquals(10, WeeklyPrompts.history(day(2020, 1, 1), now, monday, limit = 10).size)
    }

    @Test
    fun theReminderComesOnTheSixthDayAndSkipsAWeekThatIsDone() {
        val wednesday = LocalDateTime.of(2026, 11, 25, 12, 0)
        val (prompt, time) = WeeklyPrompts.nextReminder(wednesday, monday, currentWeekDone = false)
        assertEquals(LocalDateTime.of(2026, 11, 28, 10, 0), time)
        assertEquals(DayOfWeek.SATURDAY, time.dayOfWeek)
        val (next, later) = WeeklyPrompts.nextReminder(wednesday, monday, currentWeekDone = true)
        assertEquals(prompt.index + 1, next.index)
        assertEquals(LocalDateTime.of(2026, 12, 5, 10, 0), later)
        // Saturday has passed: next week's.
        val sunday = LocalDateTime.of(2026, 11, 29, 9, 0)
        assertEquals(prompt.index + 1, WeeklyPrompts.nextReminder(sunday, monday, currentWeekDone = false).first.index)
    }
}
