/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import java.time.LocalDate

/**
 * A search chip (SPEC §7.7, SR-1, SR-2, as iOS `SearchFilter`). Chips of different kinds narrow the search (AND), chips
 * of the same kind widen it (OR).
 */
@Serializable
sealed interface SearchFilter {
    /** What makes two chips the same chip (iOS `SearchFilter.id`). */
    val key: String

    /** Words searched in names, folders, places, captions and tags (SR-3). */
    @Serializable
    @SerialName("text")
    data class Text(val text: String) : SearchFilter {
        override val key: String get() = "text:${text.lowercase()}"
    }

    /** A place or country of the index (`media.place`, `media.place_country`). */
    @Serializable
    @SerialName("place")
    data class Place(val name: String) : SearchFilter {
        override val key: String get() = "place:$name"
    }

    /** A person of the Recognize app, by its cluster id (PE-1). */
    @Serializable
    @SerialName("person")
    data class Person(val id: Long, val name: String) : SearchFilter {
        override val key: String get() = "person:$id"
    }

    /** A system tag (TG-1). */
    @Serializable
    @SerialName("tag")
    data class Tag(val id: Long, val name: String) : SearchFilter {
        override val key: String get() = "tag:$id"
    }

    /** An own or shared album (AL-1, SH-3), by its id in the library database. */
    @Serializable
    @SerialName("album")
    data class Album(val id: Long, val title: String) : SearchFilter {
        override val key: String get() = "album:$id"
    }

    /** Days from [startDay] up to, not including, [endDay] (epoch days, in the device's calendar). */
    @Serializable
    @SerialName("date")
    data class DateRange(val startDay: Long, val endDay: Long) : SearchFilter {
        constructor(start: LocalDate, endExclusive: LocalDate) : this(start.toEpochDay(), endExclusive.toEpochDay())

        val start: LocalDate get() = LocalDate.ofEpochDay(startDay)
        val endExclusive: LocalDate get() = LocalDate.ofEpochDay(endDay)
        override val key: String get() = "date:$startDay-$endDay"
    }

    @Serializable
    @SerialName("favorites")
    data object Favorites : SearchFilter {
        override val key: String get() = "favorites"
    }

    @Serializable
    @SerialName("videos")
    data object Videos : SearchFilter {
        override val key: String get() = "videos"
    }

    /** Still photos only, no videos (iOS §16.2 `.photos`). */
    @Serializable
    @SerialName("photos")
    data object Photos : SearchFilter {
        override val key: String get() = "photos"
    }

    /** Rated at least this many stars (1–5; the rating tags of SPEC §7.8, as iOS `.rating(atLeast:)`). */
    @Serializable
    @SerialName("rating")
    data class Rating(val stars: Int) : SearchFilter {
        override val key: String get() = "rating:$stars"
    }

    /**
     * Taken with this camera, as Insights names it ("Fujifilm X100V", "iPhone 15 Pro"; SPEC §7.8, as iOS
     * `SearchFilter.camera`, iOS SPEC §22.3).
     */
    @Serializable
    @SerialName("camera")
    data class Camera(val name: String) : SearchFilter {
        override val key: String get() = "camera:$name"
    }

    /** Taken with this lens ("XF23mmF2 R WR"; as iOS `SearchFilter.lens`). */
    @Serializable
    @SerialName("lens")
    data class Lens(val name: String) : SearchFilter {
        override val key: String get() = "lens:$name"
    }

    /** Narrows by what the photos are, not by typed words. */
    val structured: Boolean get() = this !is Text

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** For navigation keys (the viewer paging through the results) and saved state. */
        fun encode(filters: List<SearchFilter>): String = json.encodeToString(filters)

        /** The chips of [encode]; null for text that is not a search. */
        fun decode(text: String): List<SearchFilter>? = try {
            json.decodeFromString<List<SearchFilter>>(text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        /** Several searches, for the recent searches (iOS `RecentSearches`). */
        fun encodeSearches(searches: List<List<SearchFilter>>): String = json.encodeToString(searches)

        /**
         * The searches of [encodeSearches]. A search with a chip this version does not know would mean something else
         * without it, so it is left out; text that is not a list gives none.
         */
        fun decodeSearches(text: String): List<List<SearchFilter>> = try {
            json.parseToJsonElement(text).jsonArray.mapNotNull { search ->
                val chips = (search as? JsonArray) ?: return@mapNotNull null
                runCatching { chips.map { json.decodeFromJsonElement<SearchFilter>(it) } }.getOrNull()
            }
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }
}
