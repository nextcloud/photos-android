/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Names from a pattern (SPEC §7.16), the cases of photos-apple `OrganizeTests` and more. */
class RenamePatternTest {
    private fun day(year: Int, month: Int, day: Int, hour: Int = 0) =
        LocalDateTime.of(year, month, day, hour, 0).toEpochSecond(ZoneOffset.UTC)

    private fun item(
        id: Long,
        time: Long = day(2024, 6, 14),
        path: String = "/Photos/IMG_$id.jpg",
        place: String? = null,
    ) = RenameItem(
        fileId = id,
        name = path.substringAfterLast('/'),
        directory = path.substringBeforeLast('/'),
        instant = time,
        wallClock = time,
        place = place,
    )

    @Test
    fun renamesWithPatterns() {
        val items = listOf(
            item(1, day(2024, 6, 14, 9), "/Photos/Trip/IMG_0001.JPG", place = "Rome"),
            item(2, day(2024, 6, 13, 18), "/Photos/Trip/IMG_0002.heic", place = "Rome"),
            item(3, day(2024, 6, 15, 7), "/Photos/Trip/DSC_9.jpg"),
        )
        val names = RenamePattern("{date} {place} {counter}").names(items)
        // The counter follows the capture time.
        assertEquals("2024-06-13 Rome 001.heic", names[2])
        assertEquals("2024-06-14 Rome 002.JPG", names[1])
        assertEquals("2024-06-15 003.jpg", names[3])
        val padded = RenamePattern("Trip_{counter:2}_{name}", start = 9).names(items)
        assertEquals("Trip_09_IMG_0002.heic", padded[2])
        assertEquals("Trip_11_DSC_9.jpg", padded[3])
    }

    @Test
    fun avoidsCollisionsAndForbiddenCharacters() {
        val items =
            listOf(item(1, path = "/Photos/a.jpg"), item(2, path = "/Photos/b.jpg"), item(3, path = "/Other/c.jpg"))
        val names = RenamePattern(
            "Holiday",
        ).names(items, existing = mapOf("/Photos" to setOf("holiday.jpg", "a.jpg", "b.jpg")))
        assertEquals("Holiday (2).jpg", names[1])
        assertEquals("Holiday (3).jpg", names[2])
        // Another folder: no collision.
        assertEquals("Holiday.jpg", names[3])
        // A file may keep its own name.
        assertEquals("a.jpg", RenamePattern("{name}").names(listOf(items[0]), mapOf("/Photos" to setOf("a.jpg")))[1])
        assertEquals("a-b- {unknown}.jpg", RenamePattern("a/b: {unknown}?").names(listOf(items[0]))[1])
        assertEquals("a.jpg", RenamePattern("   ").names(listOf(items[0]))[1])
    }

    @Test
    fun usesTheWallClockTimeForNames() {
        // 23:30 UTC on the 14th is 01:30 on the 15th in +02:00.
        val instant = day(2024, 6, 14, 23) + 1800
        val photo = item(1, instant).copy(wallClock = instant + 7200)
        assertEquals("2024-06-15_01-30-00", RenamePattern("{date}_{time}").render(photo, counter = 1))
    }

    @Test
    fun usesCameraCountryAndTheOtherTokens() {
        val photo = item(1, day(2024, 6, 14, 9) + 125).copy(country = "Italy", camera = "Fujifilm X100V")
        assertEquals(
            "2024 06 14 09 02 05 Italy Fujifilm X100V 0042 {Counter-x}",
            RenamePattern("{year} {month} {DAY} {hour} {minute} {second} {country} {camera} {counter:4} {Counter:x}")
                .render(photo, counter = 42),
        )
        // Without an extension the name has none; a name that starts with a dot keeps it as its name.
        assertEquals("", RenamePattern.extension(".hidden"))
        assertEquals("x", RenamePattern("x").names(listOf(item(2, path = "/Photos/README")))[2])
        // An unclosed brace stays as typed.
        assertEquals("a {date", RenamePattern("a {date").render(photo, counter = 1))
    }
}
