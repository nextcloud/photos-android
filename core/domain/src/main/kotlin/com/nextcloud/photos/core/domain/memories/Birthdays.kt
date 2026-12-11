/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

import com.nextcloud.photos.core.domain.search.SearchText
import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.People
import com.nextcloud.photos.core.model.PersonBirthday
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId

/**
 * Birthdays from Nextcloud Contacts with the people of the photos (SPEC §7.9, ported from photos-apple `Birthdays`,
 * iOS §22.3): who is whom, the "Anna's birthday" memories (their photos around the day, over the years), the next
 * birthday and the age.
 */
object Birthdays {
    /** Photos this many days before and after the birthday belong to it (the party is often at the weekend). */
    const val WINDOW_DAYS = 3L

    /** A birthday memory needs at least this many photos. */
    const val MINIMUM_PHOTOS = 3

    /** The reminder on the day comes at this time (as iOS). */
    val REMINDER_TIME: LocalTime = LocalTime.of(9, 0)

    private const val LEAP_DAY = 29
    private const val DAY_BEFORE_LEAP_DAY = 28

    /**
     * Which person is which contact, by name (case and accents ignored):
     *  1. the person's name is the contact's full name, or one of its nicknames;
     *  2. else the person's name is a contact's given name (or the first word of its name), when exactly one contact
     *     has that first name and exactly one person is called so.
     * A person matched twice is left out rather than guessed; unnamed people (all digits) are never matched.
     */
    fun match(people: List<String>, contacts: List<ContactBirthday>): List<PersonBirthday> {
        val byFullName = HashMap<String, MutableSet<ContactBirthday>>()
        val byFirstName = HashMap<String, MutableSet<ContactBirthday>>()
        contacts.forEach { contact ->
            (listOf(contact.name) + contact.nicknames).forEach { name ->
                byFullName.getOrPut(key(name)) { LinkedHashSet() } += contact
            }
            val first = contact.givenName ?: contact.name.trim().split(' ').firstOrNull()
            if (!first.isNullOrBlank()) byFirstName.getOrPut(key(first)) { LinkedHashSet() } += contact
        }
        val personCounts = people.groupingBy(::key).eachCount()
        return people.filterNot(People::isUnnamed).mapNotNull { person ->
            val name = key(person)
            val full = byFullName[name].orEmpty()
            val candidates = byFirstName[name].orEmpty()
            when {
                full.size == 1 -> PersonBirthday(person, full.first())

                full.isEmpty() && personCounts[name] == 1 && candidates.size == 1 ->
                    PersonBirthday(person, candidates.first())

                else -> null
            }
        }.sortedBy { it.person }
    }

    /** The birthday in [year] (29 February on the 28th in other years). */
    fun date(birthday: ContactBirthday, year: Int): LocalDate {
        val leapDay = birthday.month == Month.FEBRUARY.value && birthday.day == LEAP_DAY
        val day = if (leapDay && !java.time.Year.isLeap(year.toLong())) DAY_BEFORE_LEAP_DAY else birthday.day
        return LocalDate.of(year, birthday.month, day)
    }

    /** The next birthday from [today] on (today's counts). */
    fun next(birthday: ContactBirthday, today: LocalDate): LocalDate =
        date(birthday, today.year).takeIf { !it.isBefore(today) } ?: date(birthday, today.year + 1)

    /** Whether [today] is the birthday. */
    fun isToday(birthday: ContactBirthday, today: LocalDate): Boolean = date(birthday, today.year) == today

    /**
     * When the next reminder is due after [now]: 9:00 on the nearest birthday whose 9:00 is still to come (a birthday
     * today after 9:00 waits for next year). Null without birthdays.
     */
    fun nextReminder(birthdays: List<PersonBirthday>, now: LocalDateTime): LocalDateTime? = birthdays.map { birthday ->
        val today = next(birthday.contact, now.toLocalDate()).atTime(REMINDER_TIME)
        if (today.isAfter(now)) today else next(birthday.contact, now.toLocalDate().plusDays(1)).atTime(REMINDER_TIME)
    }.minOrNull()

    /** How old the person turns on the birthday in [year], when the contact has the year of birth. */
    fun age(birthday: ContactBirthday, year: Int): Int? = birthday.year?.takeIf { year > it }?.let { year - it }

    /**
     * "Anna's birthday": the person's photos within [WINDOW_DAYS] of each birthday, over the years, oldest first, up
     * to [today]; the cover is the newest favourite, else the newest photo. Null with fewer than [MINIMUM_PHOTOS].
     */
    fun memory(birthday: PersonBirthday, photos: List<MemoryCandidate>, today: LocalDate, zone: ZoneId): Memory? {
        val chosen = photos.map { it to it.day(zone) }
            .filter { (_, day) -> !day.isAfter(today) && isAround(birthday.contact, day) }
            .sortedWith(compareBy({ it.first.instant }, { it.first.fileId }))
        if (chosen.size < MINIMUM_PHOTOS) return null
        val cover = chosen.lastOrNull { it.first.favorite } ?: chosen.last()
        val days = chosen.map { it.second }
        return Memory(
            id = "birthday-${birthday.contact.uid}",
            kind = MemoryKind.Birthday(birthday.person),
            firstDay = days.min(),
            lastDay = days.max(),
            cover = cover.first.fileId,
            items = chosen.map { it.first.fileId },
        )
    }

    /**
     * The people's birthday memories that have enough photos, the next birthday first (then by name); [photos] gives
     * a person's photos.
     */
    fun memories(
        birthdays: List<PersonBirthday>,
        photos: (String) -> List<MemoryCandidate>,
        today: LocalDate,
        zone: ZoneId,
    ): List<BirthdayMemory> = birthdays
        .mapNotNull { birthday ->
            memory(birthday, photos(birthday.person), today, zone)?.let { BirthdayMemory(birthday, it) }
        }
        .sortedWith(compareBy({ next(it.birthday.contact, today) }, { it.birthday.person }))

    private fun isAround(birthday: ContactBirthday, day: LocalDate): Boolean =
        (day.year - 1..day.year + 1).any { year ->
            val date = date(birthday, year)
            !day.isBefore(date.minusDays(WINDOW_DAYS)) && !day.isAfter(date.plusDays(WINDOW_DAYS))
        }

    private fun key(name: String): String = SearchText.fold(name).trim()
}
