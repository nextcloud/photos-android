/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import java.time.LocalDate

/** Chooses the photos of a collage from a memory or an album (SPEC §8, as photos-apple `CollagePicker`). */
object CollagePicker {
    /** How many photos a collage from a memory or album starts with. */
    const val DEFAULT_COUNT = 6

    /**
     * Up to [count] photos (no videos, no screenshots): favourites first (at most half), then photos spread evenly over
     * the time the set covers. The best one comes first (the large one of a magazine layout), the others by time.
     */
    fun pick(items: List<MediaItem>, count: Int = DEFAULT_COUNT, hasPeople: Set<Long> = emptySet()): List<MediaItem> {
        val photos = items.filter {
            it.kind == MediaKind.IMAGE && !it.isLivePhotoVideo && PhotoOfTheDay.quality(candidate(it, false)) >= 0
        }.sortedBy { it.captureTime }
        if (count <= 0 || photos.isEmpty()) return emptyList()
        val chosen = if (photos.size <= count) {
            photos
        } else {
            val favorites = photos.filter { it.favorite }
            val fromFavorites = spread(favorites, min(favorites.size, count / 2))
            val taken = fromFavorites.mapTo(HashSet()) { it.fileId }
            fromFavorites + spread(photos.filterNot { it.fileId in taken }, count - fromFavorites.size)
        }
        val hero = chosen.maxWithOrNull(
            compareBy<MediaItem> { PhotoOfTheDay.quality(candidate(it, it.fileId in hasPeople)) }
                .thenByDescending { it.captureTime },
        ) ?: return emptyList()
        return listOf(hero) + chosen.filter { it.fileId != hero.fileId }.sortedBy { it.captureTime }
    }

    /** [count] items evenly spaced through [items] (which are in time order). */
    fun <T> spread(items: List<T>, count: Int): List<T> {
        if (count <= 0 || items.isEmpty()) return emptyList()
        if (items.size <= count) return items
        val step = items.size.toDouble() / count
        return (0 until count).map { items[(it * step + step / 2).toInt()] }
    }

    /** The order after the user swapped two photos. */
    fun swapped(order: List<Long>, first: Long, second: Long): List<Long> {
        val a = order.indexOf(first)
        val b = order.indexOf(second)
        if (a < 0 || b < 0) return order
        return order.toMutableList().also {
            it[a] = order[b]
            it[b] = order[a]
        }
    }

    private fun min(a: Int, b: Int) = if (a < b) a else b

    private fun candidate(item: MediaItem, hasPeople: Boolean) = DailyPhotoCandidate(
        fileId = item.fileId,
        date = LocalDate.ofEpochDay(0),
        isFavorite = item.favorite,
        width = item.width ?: 0,
        height = item.height ?: 0,
        name = item.name,
        mimeType = item.mimeType,
        place = item.place,
        hasPeople = hasPeople,
    )
}
