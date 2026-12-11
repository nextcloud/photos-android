/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import com.nextcloud.photos.core.model.MapArea
import java.time.Instant
import java.time.ZoneId

/** A spot the user took photos at in several years: "Lisbon · 2014 · 2019 · 2025" (SPEC §7.8, as iOS §15.6 TN-1). */
data class ThenAndNowSpot(
    val id: String,
    val center: GeoCoordinate,
    /** The server's name of the place (most frequent among the photos), null when it has none. */
    val placeName: String?,
    val countryCode: String?,
    /** Oldest first; at least [ThenAndNow.MINIMUM_YEARS]. */
    val years: List<Year>,
) {
    /** The photos of one year at the spot, the one that shows it best first. */
    data class Year(val year: Int, val items: List<Long>) {
        init {
            require(items.isNotEmpty()) { "a year of a spot has photos" }
        }

        /** The photo the side-by-side and the time-lapse show for this year. */
        val cover: Long get() = items[0]
    }

    val itemCount: Int get() = years.sumOf { it.items.size }
    val allItems: List<Long> get() = years.flatMap { it.items }

    /** The photos of the time-lapse and the side-by-side view, one per year, oldest first. */
    val covers: List<Long> get() = years.map { it.cover }
}

/**
 * Finds "Then and now" spots on the device (as iOS `ThenAndNow`): geotagged photos within about 100 m of each other,
 * taken in at least two different years. The view each year shows best is chosen by [alignedYears] once photos are
 * compared; without that, favourites and photos nearest the spot's middle come first.
 */
@Suppress("TooManyFunctions") // spots, their titles and areas, as iOS `ThenAndNow`
object ThenAndNow {
    /** Photos within this distance (metres) count as the same spot. */
    const val RADIUS = 100.0
    const val MINIMUM_YEARS = 2

    /** The photos of one year compared with the other years' when the matching view is looked for. */
    const val COMPARED_PER_YEAR = 12
    private const val UNCOMPARABLE = 1_000.0
    private const val ANCHOR_CANDIDATES = 4
    private const val MAXIMUM_TITLE_YEARS = 4

    /**
     * All spots of a library, the best first: most years, then the longest time between first and last, then the
     * most recent. Spots are discs of [RADIUS] around the first photo taken there (oldest photos seed them), so the
     * result does not depend on the order of the rows.
     */
    fun spots(items: List<LocatedItem>, zone: ZoneId = ZoneId.systemDefault()): List<ThenAndNowSpot> {
        val sorted = items.filter { it.coordinate.isValid }
            .sortedWith(compareBy<LocatedItem> { it.timestamp }.thenBy { it.fileId })
        val seeds = mutableListOf<GeoCoordinate>()
        val members = mutableListOf<MutableList<LocatedItem>>()
        val grid = GeoGrid<Int>(RADIUS)
        for (item in sorted) {
            val nearest = grid.candidates(item.coordinate)
                .map { it to seeds[it].distance(item.coordinate) }
                .filter { it.second <= RADIUS }
                .minWithOrNull(compareBy<Pair<Int, Double>> { it.second }.thenBy { it.first })
            if (nearest != null) {
                members[nearest.first] += item
            } else {
                grid.insert(seeds.size, item.coordinate)
                seeds += item.coordinate
                members += mutableListOf(item)
            }
        }
        return members.mapNotNull { spot(it, null, zone) }.sortedWith(RANK.reversed())
    }

    /**
     * The spot around one photo (the viewer's "Then and now"): the photos within [RADIUS] of it, if they span at
     * least two years. The photo itself leads its year. [nearby] may contain more (a box around it from the index).
     */
    fun spotAround(
        item: LocatedItem,
        nearby: List<LocatedItem>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ThenAndNowSpot? {
        if (!item.coordinate.isValid) return null
        val close = nearby.filter {
            it.fileId != item.fileId && it.coordinate.isValid && it.coordinate.distance(item.coordinate) <= RADIUS
        } + item
        return spot(close, item.fileId, zone)
    }

    /** The id under which the spot around [fileId] opens (from the viewer): not one of the library's spots. */
    fun aroundId(fileId: Long): String = "$AROUND_PREFIX$fileId"

    /** The photo of an [aroundId], or null for one of the library's spots. */
    fun anchorOf(id: String): Long? =
        id.removePrefix(AROUND_PREFIX).takeIf { id.startsWith(AROUND_PREFIX) }?.toLongOrNull()

    private const val AROUND_PREFIX = "around-"

    private fun year(item: LocatedItem, zone: ZoneId) = Instant.ofEpochSecond(item.timestamp).atZone(zone).year

    /** The photos of each year of a spot, best first: the anchor, favourites, then the photos nearest its middle. */
    internal fun spot(items: List<LocatedItem>, anchor: Long?, zone: ZoneId): ThenAndNowSpot? {
        val byYear = items.groupBy { year(it, zone) }
        if (byYear.size < MINIMUM_YEARS) return null
        val center = GeoCentroid().apply { items.forEach { add(it.coordinate) } }.value ?: return null
        val order = compareBy<LocatedItem>({ if (it.fileId == anchor) 0 else 1 }, { if (it.isFavorite) 0 else 1 })
            .thenBy { it.coordinate.distance(center) }
            .thenByDescending { it.timestamp }
            .thenByDescending { it.fileId }
        val years = byYear.keys.sorted().map { year ->
            ThenAndNowSpot.Year(year, byYear.getValue(year).sortedWith(order).map { it.fileId })
        }
        val oldest = items.minWith(compareBy<LocatedItem> { it.timestamp }.thenBy { it.fileId })
        val seed = anchor?.let { id -> items.firstOrNull { it.fileId == id } } ?: oldest
        return ThenAndNowSpot(
            id = "spot-${seed.fileId}",
            center = center,
            placeName = mostFrequent(items.map { it.place }),
            countryCode = mostFrequent(items.map { it.countryCode }),
            years = years,
        )
    }

    private val RANK: Comparator<ThenAndNowSpot> = compareBy<ThenAndNowSpot> { it.years.size }
        .thenBy { (it.years.lastOrNull()?.year ?: 0) - (it.years.firstOrNull()?.year ?: 0) }
        .thenBy { it.years.lastOrNull()?.year ?: 0 }
        .thenBy { it.itemCount }
        .thenBy { it.id }

    /**
     * One spot per place name, best first: the row in Places and Memories shows different places, not five corners of
     * the same city. Spots without a name are all kept.
     */
    fun distinctPlaces(spots: List<ThenAndNowSpot>, limit: Int): List<ThenAndNowSpot> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<ThenAndNowSpot>()
        for (spot in spots) {
            if (result.size >= limit) break
            val name = spot.placeName
            if (name == null || seen.add(name)) result += spot
        }
        return result
    }

    /**
     * The photos of a year that are compared with the others: the first ones (favourites, the middle of the spot) and
     * then evenly spread over the rest, at most [limit].
     */
    fun compared(year: ThenAndNowSpot.Year, limit: Int = COMPARED_PER_YEAR): List<Long> {
        val items = year.items
        if (items.size <= limit || limit <= 1) return items.take(maxOf(limit, 1))
        val head = limit / 2
        val rest = items.size - head
        val tail = limit - head
        return items.take(head) + (0 until tail).map { items[head + it * rest / tail] }
    }

    /**
     * The years of a spot with the photos that show the same view first. [distance] compares two photos (smaller is
     * more alike; null when either could not be looked at). The anchor is chosen among the first photos of
     * [anchorYear] (default: the newest year) as the one the other years match best; each other year then leads with
     * its photo closest to the anchor. Years whose photos cannot be compared keep their order.
     */
    fun alignedYears(
        spot: ThenAndNowSpot,
        anchorYear: Int? = null,
        anchorCandidates: Int = ANCHOR_CANDIDATES,
        distance: (Long, Long) -> Double?,
    ): ThenAndNowSpot {
        val wanted = anchorYear ?: spot.years.lastOrNull()?.year
        val anchorIndex = spot.years.indexOfFirst { it.year == wanted }.takeIf { it >= 0 } ?: return spot
        val candidates = spot.years[anchorIndex].items.take(maxOf(1, anchorCandidates))
        val others = spot.years.indices.filter { it != anchorIndex }
        val compared = others.map { compared(spot.years[it]) }
        var best: Triple<Long, Double, List<Long?>>? = null
        for (anchor in candidates) {
            var score = 0.0
            val picks = compared.map { list ->
                val pick = list.mapNotNull { id -> distance(anchor, id)?.let { id to it } }
                    .minWithOrNull(compareBy<Pair<Long, Double>> { it.second }.thenBy { it.first })
                // A year that cannot be compared costs as much as an unlike photo.
                score += pick?.second ?: UNCOMPARABLE
                pick?.first
            }
            if (best == null || score < best.second) best = Triple(anchor, score, picks)
        }
        val chosen = best ?: return spot
        val years = spot.years.toMutableList()
        years[anchorIndex] = years[anchorIndex].copy(items = leading(chosen.first, years[anchorIndex].items))
        others.forEachIndexed { position, index ->
            chosen.third[position]?.let { years[index] = years[index].copy(items = leading(it, years[index].items)) }
        }
        return spot.copy(years = years)
    }

    private fun leading(id: Long, items: List<Long>): List<Long> = listOf(id) + items.filter { it != id }

    /**
     * The map area that holds a spot's photos (of [year], or of all years): a box twice [RADIUS] around its middle,
     * since a spot is a disc around its first photo, not around its middle. The library's area grid and the viewer
     * page through it.
     */
    fun area(spot: ThenAndNowSpot, year: Int? = null, zone: ZoneId = ZoneId.systemDefault()): MapArea {
        val from = year?.let { java.time.LocalDate.of(it, 1, 1).atStartOfDay(zone).toEpochSecond() }
        val to = year?.let { java.time.LocalDate.of(it + 1, 1, 1).atStartOfDay(zone).toEpochSecond() }
        return box(spot.center, 2 * RADIUS, spot.center.latitude).copy(from = from, to = to)
    }

    /**
     * The box the index is searched in for the spot around a photo at [center] (the viewer's "Then and now", as iOS
     * `thenAndNowSpot(around:)`): [RADIUS] around it, across the antimeridian as west > east.
     */
    fun searchBox(center: GeoCoordinate): MapArea {
        // The longitude reach at the box's edge nearest the pole (as iOS), so no photo within the radius is missed.
        val edge = kotlin.math.abs(center.latitude) + RADIUS / METRES_PER_DEGREE
        return box(center, RADIUS, edge.coerceAtMost(GeoCoordinate.MAX_LATITUDE))
    }

    /** [metres] around [center]; the longitude reach is the one at [scaleLatitude]. */
    private fun box(center: GeoCoordinate, metres: Double, scaleLatitude: Double): MapArea {
        val latitude = metres / METRES_PER_DEGREE
        val scale = kotlin.math.cos(Math.toRadians(scaleLatitude)).coerceAtLeast(MIN_SCALE)
        val longitude = (latitude / scale).coerceAtMost(GeoCoordinate.MAX_LONGITUDE)
        var west = center.longitude - longitude
        var east = center.longitude + longitude
        if (west < -GeoCoordinate.MAX_LONGITUDE) west += 2 * GeoCoordinate.MAX_LONGITUDE
        if (east > GeoCoordinate.MAX_LONGITUDE) east -= 2 * GeoCoordinate.MAX_LONGITUDE
        return MapArea(
            west = west,
            south = (center.latitude - latitude).coerceAtLeast(-GeoCoordinate.MAX_LATITUDE),
            east = east,
            north = (center.latitude + latitude).coerceAtMost(GeoCoordinate.MAX_LATITUDE),
        )
    }

    private const val METRES_PER_DEGREE = 111_195.0
    private const val MIN_SCALE = 1e-3

    /** "Lisbon · 2014 · 2019 · 2025": the place's name (or [fallback]) and the years, as many as fit. */
    fun title(spot: ThenAndNowSpot, fallback: String, maximumYears: Int = MAXIMUM_TITLE_YEARS): String =
        (listOf(spot.placeName ?: fallback) + yearList(spot, maximumYears)).joinToString(" · ")

    /** The years as shown in a title: all when they fit, else the first ones, "…" and the last. */
    fun yearList(spot: ThenAndNowSpot, maximum: Int = MAXIMUM_TITLE_YEARS): List<String> {
        val years = spot.years.map { it.year.toString() }
        if (years.size <= maximum || maximum < 2) return years
        return years.take(maximum - 1) + "…" + years.last()
    }
}

/**
 * The timing of a "Then and now" time-lapse (as iOS `TimeLapsePlan`, TN-4): each year's photo is held, then
 * cross-fades into the next one, with a slow zoom. The player and an exported video both ask it what to show.
 *
 * @param hold seconds a photo is shown alone
 * @param fade seconds of the cross-fade into the next one
 * @param zoom how much a photo grows while it is shown (1: no zoom, with reduced motion)
 * @param loops whether the last photo fades back into the first (the player loops; a video does not)
 */
data class TimeLapsePlan(
    val count: Int,
    val hold: Double = 1.6,
    val fade: Double = 0.9,
    val zoom: Double = DEFAULT_ZOOM,
    val loops: Boolean = false,
) {
    /** What is on screen at one moment: photo [from], with [to] faded in over it by [mix] (0…1), each zoomed. */
    data class Moment(val from: Int, val to: Int, val mix: Double, val fromScale: Double, val toScale: Double) {
        /** The photo whose caption (year) is shown: the one that is more visible. */
        val captioned: Int get() = if (mix < HALF) from else to
    }

    /** Seconds of one photo: shown alone, then fading out. */
    val segment: Double get() = hold.coerceAtLeast(0.0) + fade.coerceAtLeast(0.0)

    private val photos: Int get() = count.coerceAtLeast(0)
    private val growth: Double get() = zoom.coerceAtLeast(1.0)

    /** Length of one pass. Without looping the last photo is held and does not fade out. */
    val duration: Double
        get() = when {
            photos == 0 -> 0.0
            loops -> photos * segment
            else -> (photos - 1) * segment + hold.coerceAtLeast(0.0)
        }

    /** What is shown [time] seconds after the start (looping plans wrap around; others stop on the last photo). */
    fun moment(time: Double): Moment {
        if (photos == 0) return Moment(0, 0, 0.0, 1.0, 1.0)
        val hold = hold.coerceAtLeast(0.0)
        val fade = fade.coerceAtLeast(0.0)
        val total = duration
        var at = time.coerceAtLeast(0.0)
        at = if (loops && total > 0) at % total else minOf(at, total)
        val segment = maxOf(segment, EPSILON)
        val index = minOf((at / segment).toInt(), photos - 1)
        val within = at - index * segment
        val isLast = index == photos - 1
        val next = if (isLast) (if (loops) 0 else index) else index + 1
        val mix = if ((isLast && !loops) || fade == 0.0) 0.0 else ((within - hold) / fade).coerceIn(0.0, 1.0)
        // Each photo grows over its own time on screen: from when it starts fading in until it has faded out.
        val span = maxOf(hold + 2 * fade, EPSILON)
        val fromProgress = minOf(1.0, (within + fade) / span)
        val toProgress = minOf(1.0, maxOf(0.0, within - hold) / span)
        return Moment(index, next, mix, 1 + (growth - 1) * fromProgress, 1 + (growth - 1) * toProgress)
    }

    /** The frame times of a video of the plan at [framesPerSecond]. */
    fun frameTimes(framesPerSecond: Int): List<Double> {
        if (framesPerSecond <= 0 || duration <= 0) return if (photos > 0) listOf(0.0) else emptyList()
        val frames = maxOf(1, kotlin.math.ceil(duration * framesPerSecond).toInt())
        return (0 until frames).map { it.toDouble() / framesPerSecond }
    }

    companion object {
        const val DEFAULT_ZOOM = 1.06
        private const val HALF = 0.5
        private const val EPSILON = 1e-9
        private const val PLAYER_HOLD = 1.8
        private const val PLAYER_FADE = 1.0
        private const val REDUCED_FADE = 0.5

        /** The plan of the player on screen: a gentle zoom unless motion is reduced, and a dissolve. */
        fun player(count: Int, reduceMotion: Boolean): TimeLapsePlan = TimeLapsePlan(
            count = count,
            hold = PLAYER_HOLD,
            fade = if (reduceMotion) REDUCED_FADE else PLAYER_FADE,
            zoom = if (reduceMotion) 1.0 else DEFAULT_ZOOM,
            loops = true,
        )
    }
}
