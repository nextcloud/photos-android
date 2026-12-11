/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import java.util.Locale

/**
 * A place of the user's photos (SPEC §7.8 MP-2, as iOS `Place`): a city the server's reverse geocoding named
 * (`nc:metadata-photos-place`), from the server's places list when it has one, else from the library index.
 *
 * @param countryCode ISO 3166-1 alpha-2 when known (Photos with the extended API, or the index's
 *   `nc:metadata-photos-place-country`)
 * @param cover a photo of the place for its card; [coverEtag] and [coverBlurHash] when the index has it
 */
data class Place(
    val name: String,
    val itemCount: Int,
    val cover: Long? = null,
    val countryCode: String? = null,
    val coverEtag: String = "",
    val coverBlurHash: String? = null,
)

/** The places grouped by country for the list (iOS PL-1): countries by name, "Other" (null) last. */
data class PlaceCountry(val code: String?, val places: List<Place>)

object Places {
    /**
     * Grouped by country when any place has one (iOS PL-1: by the country's name in [locale], unknown ones as
     * "Other" at the end), each group by count; else one group of all places by count. Ties go by name.
     */
    fun grouped(places: List<Place>, locale: Locale = Locale.getDefault()): List<PlaceCountry> {
        val byCount = places.sortedWith(
            compareByDescending<Place> {
                it.itemCount
            }.thenBy { it.name.lowercase(locale) },
        )
        if (places.none { !it.countryCode.isNullOrBlank() }) return listOf(PlaceCountry(null, byCount))
        return byCount.groupBy { it.countryCode?.takeIf(String::isNotBlank)?.uppercase(Locale.ROOT) }
            .map { (code, list) -> PlaceCountry(code, list) }
            .sortedWith(compareBy<PlaceCountry> { it.code == null }.thenBy { countryName(it.code, locale) })
    }

    /** The country's name in [locale]; the code itself for codes Java does not know. */
    fun countryName(code: String?, locale: Locale = Locale.getDefault()): String =
        code?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(locale).ifBlank { it } }.orEmpty()
}

/**
 * An area of the map with the time range it was filtered to (MP-1, "Photos in this area" and a tapped marker): its
 * photos form a grid. Longitudes are within ±180°; [west] > [east] when it crosses the antimeridian. [from] and [to]
 * are epoch seconds (end excluded), null without a time range.
 */
data class MapArea(
    val west: Double,
    val south: Double,
    val east: Double,
    val north: Double,
    val from: Long? = null,
    val to: Long? = null,
) {
    /** Whether a photo taken at [time] (epoch seconds) at this position is in the area. */
    fun contains(latitude: Double, longitude: Double, time: Long): Boolean {
        val inLongitude = if (west <= east) longitude in west..east else longitude >= west || longitude <= east
        val inTime = (from == null || time >= from) && (to == null || time < to)
        return latitude in south..north && inLongitude && inTime
    }

    /** For navigation keys and saved state: "w,s,e,n,from,to". */
    fun encode(): String = listOf(west, south, east, north, from ?: "", to ?: "").joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = ","
        private const val FULL_CIRCLE = 360.0
        private const val HALF_CIRCLE = 180.0
        private const val FIELDS = 6
        private const val EDGES = 4

        fun decode(text: String): MapArea? {
            val parts = text.split(SEPARATOR)
            if (parts.size != FIELDS) return null
            val edges = parts.take(EDGES).map { it.toDoubleOrNull() ?: return null }
            val times = parts.drop(EDGES).map { it.toLongOrNull() }
            return MapArea(edges[0], edges[1], edges[2], edges[EDGES - 1], times.first(), times.last())
        }

        /**
         * The area of a map view: west and east as MapLibre gives them (continuous, maybe beyond ±180°) brought
         * within ±180°; a view of the whole world's width spans every longitude.
         */
        fun ofView(west: Double, south: Double, east: Double, north: Double, from: Long?, to: Long?): MapArea {
            if (east - west >= FULL_CIRCLE) return MapArea(-HALF_CIRCLE, south, HALF_CIRCLE, north, from, to)
            return MapArea(wrap(west), south, wrap(east), north, from, to)
        }

        private fun wrap(longitude: Double): Double {
            val wrapped = ((longitude + HALF_CIRCLE) % FULL_CIRCLE + FULL_CIRCLE) % FULL_CIRCLE - HALF_CIRCLE
            return if (wrapped == -HALF_CIRCLE && longitude > 0) HALF_CIRCLE else wrapped
        }
    }
}

/** The photos of a place or of an area of the map (MP-1, MP-2), for a grid and the viewer paging through it. */
sealed interface MapSelection {
    data class OfPlace(val name: String) : MapSelection

    data class OfArea(val area: MapArea) : MapSelection

    /**
     * The photos taken in a country (TG-3, a country of the travel map), by its ISO 3166 [code]; taken from [from] to
     * before [to] (epoch seconds) for a year.
     */
    data class OfCountry(val code: String, val from: Long? = null, val to: Long? = null) : MapSelection

    /** For navigation keys and saved state. */
    fun encode(): String = when (this) {
        is OfPlace -> PLACE_PREFIX + name

        is OfArea -> AREA_PREFIX + area.encode()

        is OfCountry -> COUNTRY_PREFIX + listOf(code, from?.toString().orEmpty(), to?.toString().orEmpty())
            .joinToString(SEPARATOR)
    }

    companion object {
        private const val PLACE_PREFIX = "place:"
        private const val AREA_PREFIX = "area:"
        private const val COUNTRY_PREFIX = "country:"
        private const val SEPARATOR = "/"
        private const val COUNTRY_PARTS = 3

        fun decode(text: String): MapSelection? = when {
            text.startsWith(PLACE_PREFIX) -> OfPlace(text.removePrefix(PLACE_PREFIX))
            text.startsWith(AREA_PREFIX) -> MapArea.decode(text.removePrefix(AREA_PREFIX))?.let(::OfArea)
            text.startsWith(COUNTRY_PREFIX) -> decodeCountry(text.removePrefix(COUNTRY_PREFIX))
            else -> null
        }

        private fun decodeCountry(text: String): OfCountry? {
            val parts = text.split(SEPARATOR)
            if (parts.size != COUNTRY_PARTS || parts[0].isEmpty()) return null
            return OfCountry(parts[0], parts[1].toLongOrNull(), parts[2].toLongOrNull())
        }
    }
}
