/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * A rule over photos (SPEC §7.7 SR-5, as iOS `SmartRule`): conditions combined with all (and), any (or) and not. The
 * JSON is the iOS one, `{"all":[…]}`, `{"any":[…]}`, `{"not":{…}}`, conditions as `{"type":"person","value":"Anna"}`;
 * what this version does not know is kept as written ([SmartCondition.Unsupported]) and never matches.
 */
sealed interface SmartRule {
    /** Every rule matches (an empty list matches everything). */
    data class All(val rules: List<SmartRule>) : SmartRule

    /** At least one rule matches (an empty list matches nothing). */
    data class AnyOf(val rules: List<SmartRule>) : SmartRule

    data class Not(val rule: SmartRule) : SmartRule

    data class Condition(val condition: SmartCondition) : SmartRule

    fun toJson(): JsonElement = when (this) {
        is All -> JsonObject(mapOf("all" to JsonArray(rules.map { it.toJson() })))
        is AnyOf -> JsonObject(mapOf("any" to JsonArray(rules.map { it.toJson() })))
        is Not -> JsonObject(mapOf("not" to rule.toJson()))
        is Condition -> condition.toJson()
    }

    /** Every condition, depth first. */
    val conditions: List<SmartCondition>
        get() = when (this) {
            is All -> rules.flatMap { it.conditions }
            is AnyOf -> rules.flatMap { it.conditions }
            is Not -> rule.conditions
            is Condition -> listOf(condition)
        }

    companion object {
        /** Reads a rule, keeping conditions this version does not know (iOS `decodeLenient`). */
        fun fromJson(json: JsonElement): SmartRule {
            if (json !is JsonObject) return Condition(SmartCondition.Unsupported(json))
            val all = json["all"] as? JsonArray
            val any = json["any"] as? JsonArray
            val not = json["not"]
            return when {
                all != null -> All(all.map(::fromJson))
                any != null -> AnyOf(any.map(::fromJson))
                not != null -> Not(fromJson(not))
                else -> Condition(SmartCondition.fromJson(json))
            }
        }
    }
}

/** One test on a photo (iOS `SmartCondition`). */
sealed interface SmartCondition {
    /** A Recognize person, by name. */
    data class Person(val name: String) : SmartCondition

    /** The place name the server gave the photo, or its country. */
    data class Place(val name: String) : SmartCondition

    /** A system tag, by name (case-insensitive). */
    data class Tag(val name: String) : SmartCondition

    /** An album, by name. */
    data class Album(val name: String) : SmartCondition

    /** `photo`, `video`, `livePhoto`, `screenshot`, `raw` or `panorama`. */
    data class MediaType(val type: String) : SmartCondition

    data object Favorite : SmartCondition

    /** The capture time is in [start] until [end] (seconds since 1970). */
    data class DateRange(val start: Double, val end: Double) : SmartCondition

    data class WithinLastDays(val days: Int) : SmartCondition

    data class OlderThanDays(val days: Int) : SmartCondition

    /** The file is in this folder or below it (path from the user's root, `/Photos/Camera`). */
    data class Folder(val path: String) : SmartCondition

    /** The file name contains the text. */
    data class Name(val text: String) : SmartCondition

    /** The text is in the file name, place, country, caption or folder. */
    data class Text(val text: String) : SmartCondition

    /** At least this many stars (the rating tags of SPEC §7.8). */
    data class Rating(val min: Int) : SmartCondition

    /** Picked, rejected or neither (`pick`, `reject`, `none`, as iOS `CullingFlag`). */
    data class Flag(val flag: CullingFlag) : SmartCondition

    /** The camera's make or model contains the text (case-insensitive; iOS SPEC §16.4, §22.3). */
    data class Camera(val text: String) : SmartCondition

    /** The lens model contains the text. */
    data class Lens(val text: String) : SmartCondition

    /** The focal length in mm, as the camera wrote it (inclusive bounds, either may be open). */
    data class FocalLength(val min: Double?, val max: Double?) : SmartCondition

    /** The aperture as an f-number (inclusive bounds, either may be open). */
    data class Aperture(val min: Double?, val max: Double?) : SmartCondition

    /** The ISO speed (inclusive bounds, either may be open). */
    data class Iso(val min: Double?, val max: Double?) : SmartCondition

    /** A condition this version cannot evaluate (a newer one), kept as written. Never matches. */
    data class Unsupported(val json: JsonElement) : SmartCondition

    @Suppress("CyclomaticComplexMethod") // one branch per kind of condition
    fun toJson(): JsonElement = when (this) {
        is Person -> typed("person") { put(VALUE, name) }

        is Place -> typed("place") { put(VALUE, name) }

        is Tag -> typed("tag") { put(VALUE, name) }

        is Album -> typed("album") { put(VALUE, name) }

        is MediaType -> typed("mediaType") { put(VALUE, type) }

        Favorite -> typed("favorite") {}

        is DateRange -> typed("dateRange") {
            put("start", start)
            put("end", end)
        }

        is WithinLastDays -> typed("withinLastDays") { put(DAYS, days) }

        is OlderThanDays -> typed("olderThanDays") { put(DAYS, days) }

        is Folder -> typed("folder") { put(VALUE, path) }

        is Name -> typed("name") { put(VALUE, text) }

        is Text -> typed("text") { put(VALUE, text) }

        is Rating -> typed("rating") { put(MIN, min) }

        is Flag -> typed("flag") { put(VALUE, flag.name.lowercase()) }

        is Camera -> typed("camera") { put(VALUE, text) }

        is Lens -> typed("lens") { put(VALUE, text) }

        is FocalLength -> typed("focalLength") { bounds(min, max) }

        is Aperture -> typed("aperture") { bounds(min, max) }

        is Iso -> typed("iso") { bounds(min, max) }

        is Unsupported -> json
    }

    companion object {
        private const val TYPE = "type"
        private const val VALUE = "value"
        private const val DAYS = "days"
        private const val MIN = "min"
        private const val MAX = "max"

        private fun typed(type: String, fill: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
            buildJsonObject {
                put(TYPE, type)
                fill()
            }

        /** Bounds as Swift's `JSONEncoder` writes them: whole numbers without a fraction (`10`, `2.8`). */
        private fun kotlinx.serialization.json.JsonObjectBuilder.bounds(min: Double?, max: Double?) {
            min?.let { put(MIN, number(it)) }
            max?.let { put(MAX, number(it)) }
        }

        private fun number(value: Double): JsonPrimitive =
            if (value % 1.0 == 0.0 && value in WHOLE) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

        private val WHOLE = Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()

        @Suppress("CyclomaticComplexMethod") // one branch per kind of condition
        fun fromJson(json: JsonObject): SmartCondition {
            val type = (json[TYPE] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val value = (json[VALUE] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val days = (json[DAYS] as? JsonPrimitive)?.intOrNull
            val min = (json[MIN] as? JsonPrimitive)?.intOrNull
            val lower = (json[MIN] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
            val upper = (json[MAX] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
            val start = (json["start"] as? JsonPrimitive)?.doubleOrNull
            val end = (json["end"] as? JsonPrimitive)?.doubleOrNull
            return when {
                type == "favorite" -> Favorite
                type == "dateRange" && start != null && end != null -> DateRange(start, end)
                type == "withinLastDays" && days != null -> WithinLastDays(days)
                type == "olderThanDays" && days != null -> OlderThanDays(days)
                type == "rating" && min != null -> Rating(min)
                type == "focalLength" -> FocalLength(lower, upper)
                type == "aperture" -> Aperture(lower, upper)
                type == "iso" -> Iso(lower, upper)
                value == null -> null
                type == "person" -> Person(value)
                type == "place" -> Place(value)
                type == "tag" -> Tag(value)
                type == "album" -> Album(value)
                type == "mediaType" -> MediaType(value)
                type == "folder" -> Folder(value)
                type == "name" -> Name(value)
                type == "text" -> Text(value)
                type == "camera" -> Camera(value)
                type == "lens" -> Lens(value)
                type == "flag" -> CullingFlag.entries.firstOrNull { it.name.lowercase() == value }?.let(::Flag)
                else -> null
            } ?: Unsupported(json)
        }
    }
}
