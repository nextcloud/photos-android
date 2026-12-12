/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.PersonBirthday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Birthdays from Contacts with the people of the photos (the iOS `BirthdaysTests` cases). */
class BirthdaysTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val anna = ContactBirthday("a", "Anna Schmidt", "Anna", listOf("Anni"), 4, 12, 2018)
    private val ben = ContactBirthday("b", "Ben Weber", "Ben", month = 11, day = 27)
    private val benOther = ContactBirthday("b2", "Ben Müller", "Ben", month = 1, day = 2)
    private val leap = ContactBirthday("l", "Lea Leap", month = 2, day = 29, year = 2016)

    private fun photo(id: Long, year: Int, month: Int, day: Int, favorite: Boolean = false) = MemoryCandidate(
        fileId = id,
        instant = LocalDateTime.of(year, month, day, 12, 0).atZone(zone).toEpochSecond(),
        favorite = favorite,
    )

    @Test
    fun peopleAreMatchedByNameNicknameOrAUniqueFirstName() {
        val matched = Birthdays.match(listOf("Anna Schmidt", "Anni", "Ben", "12", "Carla"), listOf(anna, ben, benOther))
        assertEquals(listOf("Anna Schmidt", "Anni"), matched.map { it.person })
        // "Ben" is two contacts: not guessed. With one Ben it is.
        val one = Birthdays.match(listOf("ben", "ANNA"), listOf(anna, ben))
        assertEquals(listOf("a", "b"), one.map { it.contact.uid }.sorted())
        // Accents and case do not matter.
        assertEquals(1, Birthdays.match(listOf("anna schmidt"), listOf(anna)).size)
        assertEquals(1, Birthdays.match(listOf("Ben Muller"), listOf(benOther)).size)
    }

    @Test
    fun theBirthdayMemoryHasThePhotosAroundTheDayOverTheYears() {
        val photos = listOf(
            photo(1, 2023, 4, 12),
            photo(2, 2024, 4, 14, favorite = true),
            photo(3, 2025, 4, 9),
            photo(4, 2025, 5, 20),
            photo(5, 2024, 4, 20),
        )
        val birthday = PersonBirthday("Anna", anna)

        val memory = Birthdays.memory(birthday, photos, LocalDate.of(2026, 1, 1), zone)!!

        assertEquals(listOf(1L, 2L, 3L), memory.items)
        assertEquals(2L, memory.cover)
        assertEquals(MemoryKind.Birthday("Anna"), memory.kind)
        assertEquals("birthday-a", memory.id)
        assertEquals(LocalDate.of(2023, 4, 12), memory.firstDay)
        // Too few photos: no memory.
        assertNull(Birthdays.memory(birthday, photos.take(2), LocalDate.of(2026, 1, 1), zone))
        // Photos after today do not count.
        assertNull(Birthdays.memory(birthday, photos, LocalDate.of(2024, 12, 1), zone))
        // A birthday on New Year's Eve takes photos of the first days of January.
        val newYear = PersonBirthday("N", ContactBirthday("n", "N", month = 12, day = 31))
        val january = (1..3).map { photo(it.toLong(), 2025, 1, it) }
        assertEquals(3, Birthdays.memory(newYear, january, LocalDate.of(2026, 1, 1), zone)?.items?.size)
    }

    @Test
    fun nextTodayAndAge() {
        val today = LocalDate.of(2026, 11, 27)
        assertTrue(Birthdays.isToday(ben, today))
        assertFalse(Birthdays.isToday(anna, today))
        assertEquals(today, Birthdays.next(ben, today))
        assertEquals(LocalDate.of(2027, 4, 12), Birthdays.next(anna, today))
        assertEquals(8, Birthdays.age(anna, 2026))
        assertNull(Birthdays.age(ben, 2026))
        // 29 February: the 28th in other years.
        assertEquals(LocalDate.of(2027, 2, 28), Birthdays.date(leap, 2027))
        assertEquals(LocalDate.of(2028, 2, 29), Birthdays.date(leap, 2028))
    }

    @Test
    fun theNextBirthdayComesFirst() {
        val photos = listOf(photo(1, 2024, 4, 12), photo(2, 2024, 4, 13), photo(3, 2025, 4, 12)) +
            listOf(photo(4, 2024, 11, 27), photo(5, 2024, 11, 28), photo(6, 2025, 11, 26))
        val people = listOf(PersonBirthday("Anna", anna), PersonBirthday("Ben", ben))
        val byPerson = mapOf("Anna" to photos.take(3), "Ben" to photos.drop(3))

        val memories = Birthdays.memories(people, { byPerson[it].orEmpty() }, LocalDate.of(2026, 1, 1), zone)

        assertEquals(listOf("Anna", "Ben"), memories.map { it.birthday.person })
        val autumn = Birthdays.memories(people, { byPerson[it].orEmpty() }, LocalDate.of(2026, 6, 1), zone)
        assertEquals(listOf("Ben", "Anna"), autumn.map { it.birthday.person })
    }

    @Test
    fun theReminderIsAtNineOnTheNextBirthday() {
        val people = listOf(PersonBirthday("Anna", anna), PersonBirthday("Ben", ben))
        assertEquals(
            LocalDateTime.of(2026, 11, 27, 9, 0),
            Birthdays.nextReminder(people, LocalDateTime.of(2026, 11, 27, 8, 0)),
        )
        // After 9:00 on the day: the next one.
        assertEquals(
            LocalDateTime.of(2027, 4, 12, 9, 0),
            Birthdays.nextReminder(people, LocalDateTime.of(2026, 11, 27, 9, 30)),
        )
        assertNull(Birthdays.nextReminder(emptyList(), LocalDateTime.of(2026, 11, 27, 8, 0)))
    }
}
