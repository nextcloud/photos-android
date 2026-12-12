/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The smart filters of an album (AL-6, the album's `nc:filters`, as iOS `AlbumFilters`): the server adds every photo
 * of the user's timeline folders that matches all kinds of filter given, any of the values of each (date ranges,
 * places, names; tags on servers that know them). Filters this app does not know are kept when writing.
 *
 * @param dateRanges days, both included (the server takes milliseconds at the start of the first and of the last day)
 */
data class AlbumFilters(
    val dateRanges: List<DateRange> = emptyList(),
    val places: List<String> = emptyList(),
    val names: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    /** Filters of other kinds, written back as they came. */
    val other: Map<String, JsonElement> = emptyMap(),
) {
    data class DateRange(val start: LocalDate, val end: LocalDate)

    val isEmpty: Boolean get() = dateRanges.isEmpty() && places.isEmpty() && names.isEmpty() && tags.isEmpty()

    /** The JSON the server stores, in the web app's form: `{"date-range":[…],"places":[…],"name":[…]}`. */
    fun encode(): String {
        val fields = LinkedHashMap<String, JsonElement>()
        fields[DATE_RANGE] = JsonArray(
            dateRanges.map { range ->
                JsonObject(mapOf(START to JsonPrimitive(millis(range.start)), END to JsonPrimitive(millis(range.end))))
            },
        )
        fields[PLACES] = JsonArray(places.map(::JsonPrimitive))
        fields[NAME] = JsonArray(names.map(::JsonPrimitive))
        // As iOS: tags only when there are some (older servers fail on filters they do not know).
        if (tags.isNotEmpty()) fields[TAGS] = JsonArray(tags.map(::JsonPrimitive))
        other.forEach { (key, value) -> if (key !in fields) fields[key] = value }
        return JsonObject(fields).toString()
    }

    companion object {
        private const val DATE_RANGE = "date-range"
        private const val PLACES = "places"
        private const val NAME = "name"
        private const val TAGS = "tags"
        private const val START = "start"
        private const val END = "end"
        private val KNOWN = setOf(DATE_RANGE, PLACES, NAME, TAGS)
        private val json = Json { ignoreUnknownKeys = true }

        private fun millis(day: LocalDate): Long = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

        /** The filters of `nc:filters`; none for an empty or unreadable value. */
        fun decode(text: String?): AlbumFilters {
            if (text.isNullOrBlank()) return AlbumFilters()
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return AlbumFilters()
            fun strings(key: String) = runCatching {
                root[key]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            }.getOrNull().orEmpty()
            val ranges = runCatching {
                root[DATE_RANGE]?.jsonArray?.mapNotNull { element ->
                    val range = element as? JsonObject ?: return@mapNotNull null
                    val start = (range[START] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                    val end = (range[END] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                    DateRange(day(start), day(end))
                }
            }.getOrNull().orEmpty()
            return AlbumFilters(
                dateRanges = ranges,
                places = strings(PLACES),
                names = strings(NAME),
                tags = strings(TAGS),
                other = root.filterKeys { it !in KNOWN },
            )
        }
    }
}
