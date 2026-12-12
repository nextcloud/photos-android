/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.memories

import com.nextcloud.photos.core.domain.sharing.QuickShare
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.PersonBirthday
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * What the memory rules need to know about a photo or video: a few columns of the index.
 *
 * @param instant the capture time (epoch seconds), corrected with the EXIF where it was read (TL-2)
 * @param offset the UTC offset where it was taken (seconds), when the camera wrote one; else the device's zone counts
 * @param place `nc:metadata-photos-place`
 */
data class MemoryCandidate(
    val fileId: Long,
    val instant: Long,
    val offset: Int? = null,
    val favorite: Boolean = false,
    val place: String? = null,
) {
    /** The day it was taken, where it was taken (else in [zone]); On this day and the year in review count by it. */
    fun day(zone: ZoneId): LocalDate = CaptureTime.localDate(instant, offset, zone)
}

/** A person's birthday memory with the birthday it is about. */
data class BirthdayMemory(val birthday: PersonBirthday, val memory: Memory)

/** The memories of a library at one moment: On this day, the year in review, the trips and the birthdays. */
data class MemoriesSnapshot(
    val onThisDay: List<Memory> = emptyList(),
    val recap: Memory? = null,
    val trips: List<Memory> = emptyList(),
    /** The recaps of the other years with enough photos, newest first: each year's review plays its film (§8). */
    val pastRecaps: List<Memory> = emptyList(),
    /**
     * The people's birthday memories ("Anna's birthday", as iOS §22.3), the next birthday first; only in Memories'
     * Birthdays section, not in the strip.
     */
    val birthdays: List<BirthdayMemory> = emptyList(),
) {
    /** Years with a year in review (enough photos), newest first. */
    val reviewYears: List<Int>
        get() = (listOfNotNull(recap) + pastRecaps).mapNotNull { (it.kind as? MemoryKind.YearRecap)?.year }
            .sortedDescending()

    /** All memories, in the order of the strip: On this day (nearest year first), the year in review, trips. */
    val all: List<Memory> get() = onThisDay + listOfNotNull(recap) + trips

    val isEmpty: Boolean get() = onThisDay.isEmpty() && recap == null && trips.isEmpty()

    /** The cards at the top of the Library (TL-3): the strip is a way in, the Memories screen has them all. */
    val strip: List<Memory> get() = all.take(Memories.STRIP_LIMIT)

    fun find(id: String): Memory? = all.firstOrNull { it.id == id } ?: pastRecaps.firstOrNull { it.id == id }
        ?: birthdays.firstOrNull { it.memory.id == id }?.memory
}

/**
 * The memory rules (SPEC §7.12 ME-1…ME-3), ported from photos-apple `Memories` (the web app's
 * `src/services/memories.ts`, constants in photos-extended-api.md memories-trip-titles and timeline-memories-strip).
 * Everything is computed from the index on the device; no server has a memories API.
 *
 * Days count where the photo was taken when the camera wrote its offset, else in the device's time zone, as the
 * timeline's days (TL-2): a photo taken on 7 December in Tokyo is a memory of 7 December.
 */
object Memories {
    /** A trip ends where two photos are more than two days apart. */
    const val TRIP_GAP_SECONDS = 2 * 86_400L

    /** A trip has at least this many photos. */
    const val TRIP_MINIMUM = 8

    /** The year in review needs this many photos in the year. */
    const val RECAP_MINIMUM = 30

    /** How many photos the year in review picks. */
    const val RECAP_HIGHLIGHTS = 60

    /** On this day takes the photos of up to three days before and after today's date. */
    const val ON_THIS_DAY_WINDOW_DAYS = 3L

    /** … in each of the last 20 years. */
    const val ON_THIS_DAY_YEARS = 20

    /** At most this many cards in the Library's strip. */
    const val STRIP_LIMIT = 12

    /** The days that count as "on this day" [yearsAgo] years ago, [first] to [last] inclusive. */
    data class Window(val yearsAgo: Int, val first: LocalDate, val last: LocalDate) {
        operator fun contains(day: LocalDate): Boolean = day in first..last
    }

    /**
     * ±3 days around today's date in each of the last 20 years, nearest first. 29 February falls back to 28 February in
     * the years without it.
     */
    fun onThisDayWindows(today: LocalDate): List<Window> = (1..ON_THIS_DAY_YEARS).map { years ->
        val anchor = today.minusYears(years.toLong())
        Window(years, anchor.minusDays(ON_THIS_DAY_WINDOW_DAYS), anchor.plusDays(ON_THIS_DAY_WINDOW_DAYS))
    }

    /** How many years ago [day] is "on this day" of [today], or null. */
    fun yearsAgo(day: LocalDate, today: LocalDate): Int? = onThisDayWindows(today).firstOrNull { day in it }?.yearsAgo

    /**
     * On this day (ME-1): "1 year ago", "2 years ago"… nearest first; the cover is the first favourite, else the middle
     * photo.
     */
    fun onThisDay(items: List<MemoryCandidate>, today: LocalDate, zone: ZoneId): List<Memory> {
        val windows = onThisDayWindows(today)
        val oldest = windows.last().first
        val groups = HashMap<Int, MutableList<MemoryCandidate>>()
        for (item in items) {
            val day = item.day(zone).takeIf { it >= oldest && it < today }
            val years = day?.let { d -> windows.firstOrNull { d in it }?.yearsAgo } ?: continue
            groups.getOrPut(years) { mutableListOf() }.add(item)
        }
        return groups.keys.sorted().map { years ->
            val members = groups.getValue(years).sortedWith(TIME_ORDER)
            val cover = members.firstOrNull { it.favorite } ?: members[members.size / 2]
            memory("years-$years", MemoryKind.YearsAgo(years), members, cover, zone)
        }
    }

    /**
     * Trips (ME-2): runs of photos without a gap of more than two days, at least eight photos, newest first. The cover
     * is the photo nearest the middle time; the title is the most frequent place, and the second when it has at least
     * half as many photos ("A & B"), else the dates.
     */
    fun trips(items: List<MemoryCandidate>, zone: ZoneId): List<Memory> {
        val clusters = mutableListOf<MutableList<MemoryCandidate>>()
        for (item in items.sortedWith(TIME_ORDER)) {
            val last = clusters.lastOrNull()?.last()
            if (last != null && item.instant - last.instant <= TRIP_GAP_SECONDS) {
                clusters.last().add(item)
            } else {
                clusters.add(mutableListOf(item))
            }
        }
        return clusters.filter { it.size >= TRIP_MINIMUM }.asReversed().map { cluster ->
            val start = cluster.first().instant
            val middle = start + (cluster.last().instant - start) / 2
            val cover = cluster.minBy { abs(it.instant - middle) }
            memory("trip-$start", MemoryKind.Trip(tripPlaces(cluster)), cluster, cover, zone)
        }
    }

    /** The most frequent place, plus the second when it has at least half as many photos; ties by name. */
    fun tripPlaces(cluster: List<MemoryCandidate>): List<String> {
        val counts = cluster.mapNotNull { it.place?.takeIf(String::isNotBlank) }.groupingBy { it }.eachCount()
        val ranked = counts.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> {
                it.value
            }.thenBy { it.key },
        )
        val first = ranked.firstOrNull() ?: return emptyList()
        val second = ranked.getOrNull(1)?.takeIf { it.value * 2 >= first.value }
        return listOfNotNull(first.key, second?.key)
    }

    /**
     * The year in review (ME-3): the newest year with at least 30 photos (or [year], when it has that many); 60
     * highlights, favourites first, then evenly per month, in the order they were taken. The cover is the middle one.
     */
    fun yearRecap(items: List<MemoryCandidate>, zone: ZoneId, year: Int? = null): Memory? {
        val byYear = items.groupBy { it.day(zone).year }
        val years = year?.let(::listOf) ?: byYear.keys.sortedDescending()
        val chosenYear = years.firstOrNull { (byYear[it]?.size ?: 0) >= RECAP_MINIMUM } ?: return null
        val photos = byYear.getValue(chosenYear).sortedWith(TIME_ORDER)
        val chosen = photos.filter { it.favorite }.take(RECAP_HIGHLIGHTS).toMutableList()
        val chosenIds = chosen.mapTo(HashSet()) { it.fileId }
        val byMonth = photos.filterNot { it.fileId in chosenIds }.groupBy { it.day(zone).monthValue }
        if (byMonth.isNotEmpty()) {
            val quota = maxOf(1, (RECAP_HIGHLIGHTS - chosen.size) / byMonth.size)
            for (month in byMonth.keys.sorted()) {
                chosen += spread(byMonth.getValue(month), quota).take(RECAP_HIGHLIGHTS - chosen.size)
            }
        }
        if (chosen.isEmpty()) return null
        chosen.sortWith(TIME_ORDER)
        return memory("recap-$chosenYear", MemoryKind.YearRecap(chosenYear), chosen, chosen[chosen.size / 2], zone)
    }

    /** All memories of [items] on [today]. */
    fun compute(items: List<MemoryCandidate>, today: LocalDate, zone: ZoneId): MemoriesSnapshot = MemoriesSnapshot(
        onThisDay = onThisDay(items, today, zone),
        recap = yearRecap(items, zone),
        trips = trips(items, zone),
    )

    /**
     * The name of the album a memory is saved as (ME-4, as iOS `Memories.albumName`): [title] (the trip's or the
     * recap's title; for On this day its dates, as "1 year ago" says nothing once the year has passed), without
     * slashes (the name is a path on the server); " (2)", " (3)"… when it is taken. [fallback] when nothing is left.
     */
    fun albumName(title: String, existing: Set<String>, fallback: String): String {
        val base = QuickShare.safeTitle(title).ifEmpty { fallback }
        return QuickShare.albumName(base, existing)
    }

    /** Up to [quota] of [members], evenly spread: every n-th from the first. */
    private fun spread(members: List<MemoryCandidate>, quota: Int): List<MemoryCandidate> {
        val step = maxOf(1, members.size / quota)
        return (members.indices step step).take(quota).map { members[it] }
    }

    private val TIME_ORDER = compareBy<MemoryCandidate> { it.instant }.thenBy { it.fileId }

    private fun memory(
        id: String,
        kind: MemoryKind,
        members: List<MemoryCandidate>,
        cover: MemoryCandidate,
        zone: ZoneId,
    ): Memory {
        // Ordered by instant; with offsets from different places the days need not be in order.
        val days = members.map { it.day(zone) }
        return Memory(
            id = id,
            kind = kind,
            firstDay = days.min(),
            lastDay = days.max(),
            cover = cover.fileId,
            items = members.map { it.fileId },
        )
    }
}
