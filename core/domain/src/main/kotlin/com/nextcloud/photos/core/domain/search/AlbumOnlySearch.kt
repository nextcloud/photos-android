/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import java.time.ZoneId

/**
 * Photos only known as album members (others' photos in albums shared with the user, own photos outside the timeline
 * folders) in search (SR-3, as iOS `LibraryStore.albumOnlyMatches`): found only by searches with words or an album
 * chip (the other chips alone search the library), with the same rules as the index: every word inside their name,
 * place or the titles of their albums (case and diacritics ignored), the place, album, date, favourite and media-kind
 * chips as for indexed photos. People, tags, ratings and camera data belong to the user's own files: a search with
 * such a chip finds none of them.
 */
object AlbumOnlySearch {
    /** What the search knows of such a photo. */
    data class Photo(
        val name: String,
        val place: String?,
        /** The titles of the albums it is in, and their ids. */
        val albumTitles: List<String>,
        val albumIds: Set<Long>,
        /** Seconds since 1970. */
        val captureTime: Long,
        val video: Boolean,
        val favorite: Boolean,
    )

    /** Whether the chips look at album members at all: words or an album, and nothing only own files have. */
    fun applies(filters: List<SearchFilter>): Boolean =
        filters.any { it is SearchFilter.Text || it is SearchFilter.Album } && filters.none(::ownFilesOnly)

    fun matches(photo: Photo, filters: List<SearchFilter>, zone: ZoneId): Boolean {
        if (!applies(filters)) return false
        val text by lazy {
            SearchText.fold((listOfNotNull(photo.name, photo.place) + photo.albumTitles).joinToString(" "))
        }
        return filters.groupBy { it::class }.values.all { chips ->
            chips.any { chip ->
                when (chip) {
                    is SearchFilter.Text -> words(chip.text).let { words ->
                        words.isNotEmpty() && words.all { it in text }
                    }

                    is SearchFilter.Place -> photo.place.equals(chip.name, ignoreCase = true)

                    is SearchFilter.Album -> chip.id in photo.albumIds

                    is SearchFilter.DateRange -> photo.captureTime >= chip.start.atStartOfDay(zone).toEpochSecond() &&
                        photo.captureTime < chip.endExclusive.atStartOfDay(zone).toEpochSecond()

                    SearchFilter.Favorites -> photo.favorite

                    SearchFilter.Videos -> photo.video

                    SearchFilter.Photos -> !photo.video

                    is SearchFilter.Person, is SearchFilter.Tag, is SearchFilter.Rating, is SearchFilter.Camera,
                    is SearchFilter.Lens,
                    -> false
                }
            }
        }
    }

    private fun ownFilesOnly(filter: SearchFilter): Boolean = filter is SearchFilter.Person ||
        filter is SearchFilter.Tag || filter is SearchFilter.Rating || filter is SearchFilter.Camera ||
        filter is SearchFilter.Lens

    /** The words of a words chip as the index reads them (letters and digits), folded. */
    private fun words(text: String): List<String> = text.split(Regex("\\s+"))
        .map { word -> SearchText.fold(word.filter(Char::isLetterOrDigit)) }
        .filter { it.isNotEmpty() }
}
