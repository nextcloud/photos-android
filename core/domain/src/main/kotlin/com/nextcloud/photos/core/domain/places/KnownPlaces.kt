/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.places

import com.nextcloud.photos.core.domain.search.SearchText

/** A place name of the library with where its photos were taken (the middle of them) and how many there are. */
data class KnownPlace(val name: String, val countryCode: String?, val coordinate: GeoCoordinate, val count: Int)

/**
 * Finding a place by name in the user's own library (SPEC §7.16 "Set location…", the offline part of iOS
 * `LocationFixForm`'s search): the server's place names of the geotagged photos, matched without case and diacritics.
 * Nothing leaves the device.
 */
object KnownPlaces {
    const val LIMIT = 5

    /**
     * Every place name of [items] with the median position of its photos (one far-off photo with the same name does not
     * move it) and the most frequent country.
     */
    fun from(items: List<LocatedItem>): List<KnownPlace> = items.filter { it.place != null && it.coordinate.isValid }
        .groupBy { it.place!! }
        .map { (name, photos) ->
            KnownPlace(
                name = name,
                countryCode = mostFrequent(photos.map { it.countryCode }),
                coordinate = GeoCoordinate(
                    median(photos.map { it.coordinate.latitude }),
                    median(photos.map { it.coordinate.longitude }),
                ),
                count = photos.size,
            )
        }

    /**
     * The places whose name starts with [query], then those with a word starting with it, then those containing it;
     * each group with the most photos first; at most [limit].
     */
    fun search(query: String, places: List<KnownPlace>, limit: Int = LIMIT): List<KnownPlace> {
        val folded = SearchText.fold(query.trim())
        if (folded.isEmpty()) return emptyList()
        return places.mapNotNull { place ->
            val name = SearchText.fold(place.name)
            val rank = when {
                name.startsWith(folded) -> PREFIX
                name.split(wordBreak).any { it.startsWith(folded) } -> WORD
                name.contains(folded) -> INSIDE
                else -> null
            }
            rank?.let { it to place }
        }
            .sortedWith(
                compareBy<Pair<Int, KnownPlace>> {
                    it.first
                }.thenByDescending { it.second.count }.thenBy { it.second.name },
            )
            .take(limit)
            .map { it.second }
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    private val wordBreak = Regex("[\\s,.\\-/()]+")
    private const val PREFIX = 0
    private const val WORD = 1
    private const val INSIDE = 2
}
