/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * What the year in review needs to know about one photo or video (as photos-apple `YearReviewItem`): a few columns of
 * the index, the named people in it and the labels found on the device. [day] is where it was taken (TL-2).
 */
data class YearReviewItem(
    val fileId: Long,
    val time: Long,
    val day: LocalDate,
    val isVideo: Boolean = false,
    val isFavorite: Boolean = false,
    val location: GeoPoint? = null,
    val place: String? = null,
    val country: String? = null,
    val people: List<String> = emptyList(),
    val labels: Set<String> = emptySet(),
)

/** Where a set of photos was taken (as photos-apple `TravelStats`): places, countries, kilometres between stops. */
data class TravelStats(
    val places: List<String>,
    val countries: List<String>,
    val kilometres: Double,
    val stops: List<TravelRoute.Stop>,
) {
    /** One photo's place data. */
    data class Sample(val location: GeoPoint?, val time: Long, val place: String? = null, val country: String? = null)

    companion object {
        fun of(samples: List<Sample>): TravelStats {
            val points = samples.mapNotNull { s -> s.location?.let { TravelRoute.Point(it, s.time, s.place) } }
            val stops = TravelRoute.stops(points)
            return TravelStats(
                ranked(samples.mapNotNull { it.place }),
                ranked(samples.mapNotNull { it.country }),
                TravelRoute.kilometres(stops),
                stops,
            )
        }

        /** Distinct non-empty names, most frequent first (ties by name). */
        fun ranked(names: List<String>): List<String> = names.map { it.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
    }
}

/**
 * A year in numbers, "Wrapped" style (as photos-apple `YearInReview`, iOS §15.1 MF-3), computed on the device from the
 * index. Every number is true: a card whose number would be zero or meaningless is left out.
 */
data class YearInReview(
    val year: Int,
    val photos: Int,
    val videos: Int,
    val favorites: Int,
    /** Days with at least one photo. */
    val activeDays: Int,
    val busiestDay: Day?,
    val topMonth: Month?,
    /** Items per month, January first (12 numbers). */
    val months: List<Int>,
    val longestStreak: Streak?,
    val travel: TravelStats,
    val people: List<Count>,
    /** "dog", "cat": in how many photos. */
    val pets: List<Count>,
    val firstSnow: First?,
    val firstBeach: First?,
    /** Up to nine photos: favourites first, then spread over the year. */
    val bestOf: List<Long>,
    val cover: Long?,
) {
    data class Count(val name: String, val count: Int, val cover: Long)

    data class Day(val date: LocalDate, val count: Int, val cover: Long)

    data class Streak(val days: Int, val start: LocalDate, val end: LocalDate)

    data class First(val date: LocalDate, val fileId: Long)

    /** 1…12. */
    data class Month(val month: Int, val count: Int)

    enum class Card {
        INTRO,
        BUSIEST_DAY,
        TOP_MONTH,
        STREAK,
        TRAVEL,
        PEOPLE,
        PETS,
        FIRST_SNOW,
        FIRST_BEACH,
        FAVORITES,
        BEST_OF,
    }

    /** The cards worth showing, in order. */
    val cards: List<Card>
        get() = buildList {
            add(Card.INTRO)
            if ((busiestDay?.count ?: 0) >= BUSIEST_MINIMUM) add(Card.BUSIEST_DAY)
            if (topMonth != null && activeDays >= ACTIVE_DAYS_MINIMUM) add(Card.TOP_MONTH)
            if ((longestStreak?.days ?: 0) >= STREAK_MINIMUM) add(Card.STREAK)
            if (travels) add(Card.TRAVEL)
            if (people.isNotEmpty()) add(Card.PEOPLE)
            if (pets.any { it.count >= PET_MINIMUM }) add(Card.PETS)
            if (firstSnow != null) add(Card.FIRST_SNOW)
            if (firstBeach != null) add(Card.FIRST_BEACH)
            if (favorites > 0) add(Card.FAVORITES)
            if (bestOf.size >= BEST_OF_MINIMUM) add(Card.BEST_OF)
        }

    private val travels: Boolean
        get() = travel.places.size >= 2 || travel.countries.size >= 2 || travel.kilometres >= TRAVEL_KM_MINIMUM

    companion object {
        /** A year needs this many photos for a review (as the year recap). */
        const val MINIMUM_ITEMS = 30
        const val BEST_OF_COUNT = 9
        const val PEOPLE_SHOWN = 5
        private const val BUSIEST_MINIMUM = 5
        private const val ACTIVE_DAYS_MINIMUM = 10
        private const val STREAK_MINIMUM = 3
        private const val PET_MINIMUM = 3
        private const val BEST_OF_MINIMUM = 4
        private const val TRAVEL_KM_MINIMUM = 50.0
        private const val DECEMBER = 12
        private const val JANUARY = 1

        /** Labels of the on-device classifier that mean a pet, and what the card calls them. */
        val PET_LABELS = listOf("dog", "cat")
        val SNOW_LABELS = setOf("snow", "snowman", "snowboarding", "skiing", "blizzard")
        val BEACH_LABELS = setOf("beach", "seashore", "shore")

        /** The review of [year]; [hiddenPeople] (hidden on this device) are not named. */
        fun of(year: Int, items: List<YearReviewItem>, hiddenPeople: Set<String> = emptySet()): YearInReview {
            val sorted = items.filter { it.day.year == year }.sortedBy { it.time }
            val byDay = sorted.groupBy { it.day }
            val busiest = byDay.entries.sortedWith(compareBy({ -it.value.size }, { it.key })).firstOrNull()
            val byMonth = sorted.groupingBy { it.day.monthValue }.eachCount()
            val top = byMonth.entries.sortedWith(compareBy({ -it.value }, { it.key })).firstOrNull()
            val byPerson = HashMap<String, MutableList<YearReviewItem>>()
            for (item in sorted) {
                for (name in item.people.toSet()) {
                    if (name.isEmpty() || name in hiddenPeople || name.toIntOrNull() != null) continue
                    byPerson.getOrPut(name) { mutableListOf() } += item
                }
            }
            val byPet = PET_LABELS.associateWith { pet -> sorted.filter { pet in it.labels } }
                .filterValues { it.isNotEmpty() }
            val bestOf = bestOf(sorted, BEST_OF_COUNT)
            return YearInReview(
                year = year,
                photos = sorted.count { !it.isVideo },
                videos = sorted.count { it.isVideo },
                favorites = sorted.count { it.isFavorite },
                activeDays = byDay.size,
                busiestDay = busiest?.let { Day(it.key, it.value.size, cover(it.value)) },
                topMonth = top?.let { Month(it.key, it.value) },
                months = (1..DECEMBER).map { byMonth[it] ?: 0 },
                longestStreak = longestStreak(byDay.keys.sorted()),
                travel = TravelStats.of(sorted.map { TravelStats.Sample(it.location, it.time, it.place, it.country) }),
                people = ranked(byPerson).take(PEOPLE_SHOWN),
                pets = ranked(byPet),
                firstSnow = first(sorted, SNOW_LABELS),
                firstBeach = first(sorted, BEACH_LABELS),
                bestOf = bestOf,
                cover = bestOf.firstOrNull(),
            )
        }

        /** The year the library offers around New Year: December the year ending, January the one just ended. */
        fun seasonalYear(today: LocalDate): Int? = when (today.monthValue) {
            DECEMBER -> today.year
            JANUARY -> today.year - 1
            else -> null
        }

        private fun first(items: List<YearReviewItem>, labels: Set<String>): First? =
            items.firstOrNull { it.labels.any(labels::contains) }?.let { First(it.day, it.fileId) }

        private fun cover(items: List<YearReviewItem>): Long = (
            items.firstOrNull { it.isFavorite && !it.isVideo } ?: items.firstOrNull { !it.isVideo }
                ?: items[items.size / 2]
            ).fileId

        private fun ranked(groups: Map<String, List<YearReviewItem>>): List<Count> =
            groups.map { (name, items) -> Count(name, items.size, cover(items)) }
                .sortedWith(compareBy({ -it.count }, { it.name }))

        private fun longestStreak(days: List<LocalDate>): Streak? {
            var start = days.firstOrNull() ?: return null
            var best = Streak(1, start, start)
            var length = 1
            for ((previous, day) in days.zipWithNext()) {
                if (ChronoUnit.DAYS.between(previous, day) == 1L) {
                    length++
                } else {
                    length = 1
                    start = day
                }
                if (length > best.days) best = Streak(length, start, day)
            }
            return best
        }

        /** Favourite photos first (spread over the year), then photos spread evenly. */
        private fun bestOf(items: List<YearReviewItem>, count: Int): List<Long> {
            val stills = items.filter { !it.isVideo }
            val chosen = spread(stills.filter { it.isFavorite }, count).toMutableList()
            if (chosen.size >= count) return chosen
            val taken = chosen.toSet()
            chosen += spread(stills.filter { it.fileId !in taken }, count - chosen.size)
            return chosen
        }

        private fun spread(items: List<YearReviewItem>, count: Int): List<Long> =
            if (items.size <= count) items.map { it.fileId } else List(count) { items[it * items.size / count].fileId }
    }
}
