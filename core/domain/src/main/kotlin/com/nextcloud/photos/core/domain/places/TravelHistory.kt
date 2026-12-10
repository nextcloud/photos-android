/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// Ported rule by rule from iOS (photos-apple) so both apps find the same trips; kept in the same shape.
@file:Suppress(
    "LoopWithTooManyJumpStatements",
    "ComplexCondition",
    "CyclomaticComplexMethod",
    "TooManyFunctions",
)

package com.nextcloud.photos.core.domain.places

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Where the user has been, from the geotagged photos of the library (SPEC §7.8, as iOS §15.6 TG-1 `TravelHistory`):
 * visits, places, home, trips and countries, with stats such as "37 countries · 412,000 km". Built on the device from
 * a few columns of the index, so any screen (the travel globe, Year in Review, a widget) can ask it for a year.
 *
 * - A **visit** is a run of consecutive photos within [VISIT_RADIUS] of where it started, without a gap of more than
 *   [VISIT_GAP].
 * - A **place** is all visits within [PLACE_RADIUS] of each other (the largest visit seeds it), named after the
 *   server's most frequent place name of its photos.
 * - **Home** is the place photographed on the most different days; everything within [HOME_RADIUS] of it is home.
 * - A **trip** is a run of visits away from home, ended by a visit at home or a gap of more than [TRIP_GAP]. Its path
 *   goes from home through its visits and back home; the distance travelled is the length of these paths.
 * - A visit's **country** is the server's country code of most of its photos, else that of its place.
 */
class TravelHistory private constructor(
    val visits: List<Visit>,
    val places: List<Place>,
    /** Index into [places]. */
    val home: Int?,
    private val zone: ZoneId,
) {
    /** Times are epoch seconds; [items] oldest first. */
    data class Visit(
        val id: Int,
        val coordinate: GeoCoordinate,
        val start: Long,
        val end: Long,
        val items: List<Long>,
        val cover: Long,
        val placeName: String?,
        val countryCode: String?,
        /** Index into [places]. */
        val place: Int,
    )

    data class Place(
        val id: Int,
        val coordinate: GeoCoordinate,
        val name: String?,
        val countryCode: String?,
        /** Indexes into [visits], oldest first. */
        val visits: List<Int>,
        val itemCount: Int,
        val cover: Long,
        val firstVisit: Long,
        val lastVisit: Long,
    )

    data class Trip(
        val id: Int,
        val start: Long,
        val end: Long,
        /** Indexes into [visits], in time order. */
        val visits: List<Int>,
        /** Home, the visits, home again (without home when there is none). */
        val path: List<GeoCoordinate>,
        /** Length of [path] in metres. */
        val distance: Double,
        val itemCount: Int,
        val cover: Long,
        /** The places' names in order of the photos taken there, most first ("Lisbon & Porto"). */
        val placeNames: List<String>,
        /** The places along [path] (indexes into [places]): home, the visits' places, home. */
        val stops: List<Int>,
    )

    data class Country(
        /** ISO 3166-1 alpha-2. */
        val code: String,
        val firstVisit: Long,
        val lastVisit: Long,
        /** Years with visits, oldest first. */
        val years: List<Int>,
        val itemCount: Int,
        /** Indexes into [places]. */
        val places: List<Int>,
        val cover: Long,
    )

    /** The place farthest from home and how far (metres). */
    data class Farthest(val place: Int, val distance: Double)

    data class Stats(
        val countries: Int,
        val places: Int,
        val trips: Int,
        /** Metres along the trips' paths. */
        val distance: Double,
        val items: Int,
        val farthest: Farthest?,
    )

    /** A flight (or drive) between two places, however often it was made: what the globe draws, once per pair. */
    data class Leg(
        /** Indexes into [places], the smaller first. */
        val from: Int,
        val to: Int,
        /** How many trips travelled it (either way; there and back again counts once). */
        val count: Int,
        /** When it was last travelled (the start of the latest trip with it). */
        val latest: Long,
    ) {
        val id: String get() = "$from-$to"
    }

    val trips: List<Trip> = makeTrips()

    private fun year(time: Long): Int = Instant.ofEpochSecond(time).atZone(zone).year

    private fun isAtHome(visit: Visit): Boolean {
        val home = home ?: return false
        return visit.place == home || visit.coordinate.distance(places[home].coordinate) <= HOME_RADIUS
    }

    private fun makeTrips(): List<Trip> {
        val runs = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        for (visit in visits) {
            if (isAtHome(visit)) {
                if (current.isNotEmpty()) runs += current
                current = mutableListOf()
                continue
            }
            val last = current.lastOrNull()
            if (last != null && visit.start - visits[last].end > TRIP_GAP) {
                runs += current
                current = mutableListOf()
            }
            current += visit.id
        }
        if (current.isNotEmpty()) runs += current
        val homeCoordinate = home?.let { places[it].coordinate }
        return runs.mapIndexed { index, run ->
            val stops = run.map { visits[it].coordinate }
            val path = homeCoordinate?.let { listOf(it) + stops + it } ?: stops
            val visitPlaces = run.map { visits[it].place }
            val stopPlaces = home?.let { listOf(it) + visitPlaces + it } ?: visitPlaces
            val distance = path.zipWithNext { a, b -> a.distance(b) }.sum()
            val counts = mutableMapOf<String, Int>()
            for (visit in run) {
                places[visits[visit].place].name?.let { counts[it] = (counts[it] ?: 0) + visits[visit].items.size }
            }
            val names = counts.entries.sortedWith(
                compareByDescending<Map.Entry<String, Int>> {
                    it.value
                }.thenBy { it.key },
            )
                .map { it.key }
            val largest = run.maxWith(compareBy<Int> { visits[it].items.size }.thenByDescending { it })
            Trip(
                id = index,
                start = visits[run.first()].start,
                end = visits[run.last()].end,
                visits = run,
                path = path,
                distance = distance,
                itemCount = run.sumOf { visits[it].items.size },
                cover = visits[largest].cover,
                placeNames = names,
                stops = stopPlaces,
            )
        }
    }

    /** Years with photos, newest first (the year filter). */
    val years: List<Int> get() = visits.map { year(it.start) }.toSet().sortedDescending()

    private fun isIn(year: Int?, start: Long, end: Long): Boolean =
        year == null || (year(start) <= year && year(end) >= year)

    /** The trips of a year (those that started or ended in it), all with null. */
    fun trips(year: Int?): List<Trip> = trips.filter { isIn(year, it.start, it.end) }

    fun visits(year: Int?): List<Visit> = visits.filter { isIn(year, it.start, it.end) }

    /** The places visited in a year, most photos first. */
    fun places(year: Int?): List<Place> {
        val ids = visits(year).map { it.place }.toSet()
        return places.filter { it.id in ids }.sortedWith(compareByDescending<Place> { it.itemCount }.thenBy { it.id })
    }

    /** The different legs of the trips of a year (all with null), oldest last use first; none within one place. */
    fun legs(year: Int? = null): List<Leg> {
        val legs = mutableMapOf<String, Leg>()
        for (trip in trips(year)) {
            val seen = mutableSetOf<String>()
            for ((a, b) in trip.stops.zipWithNext()) {
                if (a == b) continue
                val leg = Leg(minOf(a, b), maxOf(a, b), 1, trip.start)
                if (!seen.add(leg.id)) continue
                val known = legs[leg.id]
                legs[leg.id] = known?.copy(count = known.count + 1, latest = maxOf(known.latest, trip.start)) ?: leg
            }
        }
        return legs.values.sortedWith(compareBy<Leg> { it.latest }.thenBy { it.id })
    }

    /** A visit's country: its photos' (from the server), else its place's. */
    fun countryCode(visit: Visit): String? = visit.countryCode ?: places[visit.place].countryCode

    /** The countries visited in a year (all with null), in order of the first visit. */
    fun countries(year: Int? = null): List<Country> {
        val result = LinkedHashMap<String, Country>()
        for (visit in visits(year)) {
            val code = countryCode(visit) ?: continue
            val visitYear = year(visit.start)
            val known = result[code]
            result[code] = known?.copy(
                lastVisit = maxOf(known.lastVisit, visit.end),
                years = if (visitYear in known.years) known.years else known.years + visitYear,
                itemCount = known.itemCount + visit.items.size,
                places = if (visit.place in known.places) known.places else known.places + visit.place,
            ) ?: Country(
                code = code,
                firstVisit = visit.start,
                lastVisit = visit.end,
                years = listOf(visitYear),
                itemCount = visit.items.size,
                places = listOf(visit.place),
                cover = places[visit.place].cover,
            )
        }
        return result.values.map { country ->
            // The cover of the place with the most photos in the country.
            val place = country.places.maxWith(compareBy<Int> { places[it].itemCount }.thenByDescending { it })
            country.copy(years = country.years.sorted(), cover = places[place].cover)
        }
    }

    /** The places without a country, largest first: what a reverse geocoder on the device has to look up. */
    val placesWithoutCountry: List<Place>
        get() = places.filter { place ->
            place.countryCode == null &&
                place.visits.any { visits[it].countryCode == null }
        }
            .sortedWith(compareByDescending<Place> { it.itemCount }.thenBy { it.id })

    /** The history with countries found on the device for places the server knows none for. */
    fun assigningCountries(codes: Map<Int, String>): TravelHistory = TravelHistory(
        visits,
        places.map { place ->
            val code = codes[place.id]
            if (code != null && place.countryCode == null) place.copy(countryCode = code.uppercase()) else place
        },
        home,
        zone,
    )

    /** Countries, places, trips and distance of a year (all with null). */
    fun stats(year: Int? = null): Stats {
        val visits = visits(year)
        val trips = trips(year)
        val placeIds = visits.map { it.place }.toSet()
        val farthest = home?.let { home ->
            placeIds.map { Farthest(it, places[it].coordinate.distance(places[home].coordinate)) }
                .fold(null as Farthest?) { best, next ->
                    if (best == null ||
                        next.distance > best.distance
                    ) {
                        next
                    } else {
                        best
                    }
                }
        }?.takeIf { it.distance > 0 }
        return Stats(
            countries = countries(year).size,
            places = placeIds.size,
            trips = trips.size,
            distance = trips.sumOf { it.distance },
            items = visits.sumOf { it.items.size },
            farthest = farthest,
        )
    }

    /** The photos of a place (in a year), oldest first. */
    fun itemsOfPlace(place: Int, year: Int? = null): List<Long> {
        if (place !in places.indices) return emptyList()
        return places[place].visits.map { visits[it] }.filter { isIn(year, it.start, it.end) }.flatMap { it.items }
    }

    /** The photos of a trip, oldest first. */
    fun itemsOfTrip(trip: Trip): List<Long> = trip.visits.flatMap { visits[it].items }

    /** The photos taken in a country (in a year), oldest first. */
    fun itemsInCountry(code: String, year: Int? = null): List<Long> =
        visits(year).filter { countryCode(it) == code }.flatMap { it.items }

    companion object {
        const val VISIT_RADIUS = 25_000.0
        const val VISIT_GAP = 2 * 86_400L
        const val PLACE_RADIUS = 25_000.0
        const val HOME_RADIUS = 50_000.0
        const val TRIP_GAP = 4 * 86_400L

        /** Countries of the world as most people count them (UN members), for "12 % of the world". */
        const val WORLD_COUNTRIES = 195
        private const val FLAG_OFFSET = 127_397
        private const val CODE_LENGTH = 2

        /** Builds the history of some geotagged photos (in any order; invalid coordinates are left out). */
        fun of(items: List<LocatedItem>, zone: ZoneId = ZoneId.systemDefault()): TravelHistory {
            val sorted = items.filter { it.coordinate.isValid }
                .sortedWith(compareBy<LocatedItem> { it.timestamp }.thenBy { it.fileId })
            val groups = visitGroups(sorted)
            val (memberships, assignment) = places(groups)
            val visits = groups.mapIndexed { index, group ->
                Visit(
                    id = index,
                    coordinate = GeoCoordinate.center(group.map { it.coordinate })!!,
                    start = group.first().timestamp,
                    end = group.last().timestamp,
                    items = group.map { it.fileId },
                    cover = cover(group),
                    placeName = mostFrequent(group.map { it.place }),
                    countryCode = mostFrequent(group.map { it.countryCode }),
                    place = assignment[index],
                )
            }
            val places = memberships.mapIndexed { index, members ->
                val centroid = GeoCentroid()
                members.forEach { centroid.add(groups[it][0].coordinate, groups[it].size) }
                val largest = members.maxWith(compareBy<Int> { groups[it].size }.thenByDescending { it })
                Place(
                    id = index,
                    coordinate = centroid.value!!,
                    name = mostFrequent(members.flatMap { member -> groups[member].map { it.place } }),
                    countryCode = mostFrequent(members.flatMap { member -> groups[member].map { it.countryCode } }),
                    visits = members,
                    itemCount = members.sumOf { groups[it].size },
                    cover = cover(groups[largest]),
                    firstVisit = groups[members.first()].first().timestamp,
                    lastVisit = groups[members.last()].last().timestamp,
                )
            }
            return TravelHistory(visits, places, home(places, visits, zone), zone)
        }

        /** Consecutive photos near where the visit started and without a long gap. */
        private fun visitGroups(sorted: List<LocatedItem>): List<List<LocatedItem>> {
            val groups = mutableListOf<MutableList<LocatedItem>>()
            var seed: GeoCoordinate? = null
            for (item in sorted) {
                val last = groups.lastOrNull()?.lastOrNull()
                val start = seed
                if (start != null && last != null && item.timestamp - last.timestamp <= VISIT_GAP &&
                    start.distance(item.coordinate) <= VISIT_RADIUS
                ) {
                    groups.last() += item
                } else {
                    groups += mutableListOf(item)
                    seed = item.coordinate
                }
            }
            return groups
        }

        /**
         * Visits within [PLACE_RADIUS] of a place's first (largest) visit belong to it. Returns the places' visits
         * (oldest first, places ordered by their first visit) and each visit's place.
         */
        private fun places(groups: List<List<LocatedItem>>): Pair<List<List<Int>>, IntArray> {
            val bySize = groups.indices.sortedWith(compareByDescending<Int> { groups[it].size }.thenBy { it })
            val seeds = mutableListOf<GeoCoordinate>()
            val members = mutableListOf<MutableList<Int>>()
            val grid = GeoGrid<Int>(PLACE_RADIUS)
            for (visit in bySize) {
                val coordinate = groups[visit][0].coordinate
                val nearest = grid.candidates(coordinate)
                    .map { it to seeds[it].distance(coordinate) }
                    .filter { it.second <= PLACE_RADIUS }
                    .minWithOrNull(compareBy<Pair<Int, Double>> { it.second }.thenBy { it.first })
                if (nearest != null) {
                    members[nearest.first] += visit
                } else {
                    grid.insert(seeds.size, coordinate)
                    seeds += coordinate
                    members += mutableListOf(visit)
                }
            }
            val places = members.map { it.sorted() }.sortedBy { it[0] }
            val assignment = IntArray(groups.size)
            places.forEachIndexed { index, visits -> visits.forEach { assignment[it] = index } }
            return places to assignment
        }

        /** A favourite, else the photo in the middle. */
        private fun cover(group: List<LocatedItem>): Long = (
            group.firstOrNull { it.isFavorite }
                ?: group[group.size / 2]
            ).fileId

        /** The place with photos on the most different days (ties: the most photos, then the first). */
        private fun home(places: List<Place>, visits: List<Visit>, zone: ZoneId): Int? {
            var best: Triple<Int, Int, Int>? = null
            for (place in places) {
                val days = mutableSetOf<LocalDate>()
                for (visit in place.visits) {
                    // Each day of the visit counts (a stay of a week at home is seven days).
                    var day = Instant.ofEpochSecond(visits[visit].start).atZone(zone).toLocalDate()
                    val last = Instant.ofEpochSecond(visits[visit].end).atZone(zone).toLocalDate()
                    while (!day.isAfter(last)) {
                        days += day
                        day = day.plusDays(1)
                    }
                }
                val current = best
                if (current == null || days.size > current.second ||
                    (days.size == current.second && place.itemCount > current.third)
                ) {
                    best = Triple(place.id, days.size, place.itemCount)
                }
            }
            return best?.first
        }

        /** The flag of a country code ("PT" → 🇵🇹), null for codes that are not two letters. */
        fun flag(code: String): String? {
            val letters = code.uppercase()
            if (letters.length != CODE_LENGTH || !letters.all { it in 'A'..'Z' }) return null
            return letters.map { String(Character.toChars(FLAG_OFFSET + it.code)) }.joinToString("")
        }

        /** The share of the world's countries, 0…1. */
        fun worldShare(countries: Int): Double = minOf(1.0, countries.toDouble() / WORLD_COUNTRIES)
    }
}
