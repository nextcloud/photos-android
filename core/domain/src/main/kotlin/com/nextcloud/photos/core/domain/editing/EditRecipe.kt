/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * A non-destructive edit of one photo in exactly the format of the iOS app (SPEC §7.16, photos-apple
 * `docs/EDIT-FORMAT.md`, `EditRecipe.swift`): stored in the user's files as `/.nextcloud-photos/edits/<fileId>.json`
 * and read by both apps.
 *
 * [edits] is what this app understands; [source] is the whole JSON object as it was read. Writing starts from
 * [source] and replaces only the keys of [edits], so what this app does not know (curves, masks, filters, RAW and Live
 * settings of the iOS app, keys of a newer version) is kept as it is (EDIT-FORMAT §7.4).
 */
data class EditRecipe(
    val edits: PhotoEdits = PhotoEdits(),
    /** When the user last changed the edit: of two versions of a recipe the later one wins. */
    val updatedAt: Instant = Instant.EPOCH,
    val original: Original? = null,
    /** The format version the recipe was read with (1 for a new one). What a file gets is [requiredVersion]. */
    val version: Int = 1,
    val source: JsonObject = EMPTY,
) {
    /** What the original was when the edit was made; informational (as iOS `EditRecipe.Original`). */
    data class Original(val name: String, val etag: String? = null, val width: Int? = null, val height: Int? = null)

    /** Why a file is not a recipe this app applies. */
    sealed interface Failure {
        /** Not an edit recipe. */
        data object NotARecipe : Failure

        /** Written by a newer app in a format this one does not know: not applied, not overwritten without asking. */
        data class NewerFormat(val version: Int) : Failure
    }

    /** The recipe as a JSON object (sorted keys): [source] with the keys of [edits] written over. */
    fun toJson(): JsonObject {
        val root = source.toMutableMap()
        root[FORMAT] = JsonPrimitive(FORMAT_NAME)
        root[UPDATED_AT] = JsonPrimitive(formatTime(updatedAt))
        original?.let { root[ORIGINAL] = it.toJson((source[ORIGINAL] as? JsonObject) ?: EMPTY) }
        root[GEOMETRY] = geometryJson((source[GEOMETRY] as? JsonObject) ?: EMPTY)
        root[ADJUSTMENTS] = adjustmentsJson((source[ADJUSTMENTS] as? JsonObject) ?: EMPTY)
        root[VERSION] = JsonPrimitive(versionOf(root))
        return JsonObject(root.toSortedMap())
    }

    /** The recipe's file: what a client writes to the server. */
    fun encode(): String = json.encodeToString(JsonElement.serializer(), toJson())

    /** The lowest format version that shows this edit completely (as iOS `requiredVersion`). */
    val requiredVersion: Int get() = toJson()[VERSION].int() ?: 1

    /**
     * Nothing is changed: the recipe would show the original. Only the keys of a recipe are looked at, so a look this
     * app does not render (a filter, curves of the iOS app) is still an edit.
     */
    val isIdentity: Boolean
        get() = toJson().filterKeys { it !in HEADER_KEYS }.values.all { it.isEmptyValue() }

    /**
     * A short, stable fingerprint of what the recipe renders (not of when or where it was made): the key of cached
     * renditions, so that a changed edit never shows an old picture.
     */
    val renderingDigest: String
        get() {
            val look = JsonObject(toJson().filterKeys { it != UPDATED_AT && it != ORIGINAL })
            val bytes = MessageDigest.getInstance("SHA-256").digest(compact.encodeToString(look).toByteArray())
            return bytes.take(DIGEST_BYTES).joinToString("") { "%02x".format(it) }
        }

    /** This recipe with other [edits], changed by the user at [now]. */
    fun edited(edits: PhotoEdits, now: Instant): EditRecipe =
        copy(edits = edits, updatedAt = now.truncatedTo(ChronoUnit.SECONDS))

    private fun geometryJson(old: JsonObject): JsonObject {
        val fields = (old - GEOMETRY_KEYS).toMutableMap()
        val turns = ((edits.rotation % PhotoEdits.QUARTER_TURNS) + PhotoEdits.QUARTER_TURNS) % PhotoEdits.QUARTER_TURNS
        if (turns != 0) fields[ROTATION] = JsonPrimitive(turns)
        if (edits.straighten != 0.0) fields[STRAIGHTEN] = JsonPrimitive(edits.straighten)
        if (edits.flipped) fields[FLIPPED] = JsonPrimitive(true)
        if (edits.aspect != CropAspect.ORIGINAL) fields[ASPECT] = JsonPrimitive(edits.aspect.key)
        if (edits.aspectLocked) fields[ASPECT_LOCKED] = JsonPrimitive(true)
        edits.crop?.takeUnless { it.isFull }?.let { crop ->
            fields[CROP] = JsonObject(
                sortedMapOf(
                    "x" to JsonPrimitive(crop.x),
                    "y" to JsonPrimitive(crop.y),
                    "width" to JsonPrimitive(crop.width),
                    "height" to JsonPrimitive(crop.height),
                ),
            )
        }
        return JsonObject(fields.toSortedMap())
    }

    private fun adjustmentsJson(old: JsonObject): JsonObject {
        val fields = (old - Adjustment.entries.map { it.key }.toSet()).toMutableMap()
        Adjustment.entries.forEach { adjustment ->
            val value = edits[adjustment]
            if (value != adjustment.neutral) fields[adjustment.key] = JsonPrimitive(value)
        }
        return JsonObject(fields.toSortedMap())
    }

    private fun Original.toJson(old: JsonObject): JsonObject {
        val fields = old.toMutableMap()
        fields["name"] = JsonPrimitive(name)
        etag?.let { fields["etag"] = JsonPrimitive(it) }
        width?.let { fields["width"] = JsonPrimitive(it) }
        height?.let { fields["height"] = JsonPrimitive(it) }
        return JsonObject(fields.toSortedMap())
    }

    @Suppress("TooManyFunctions") // reading each part of the format tolerantly
    companion object {
        /** The newest format this app reads and writes (EDIT-FORMAT §3.1). */
        const val CURRENT_VERSION = 2

        /** `format` of every recipe. */
        const val FORMAT_NAME = "nextcloud-photos-edit"

        /** The folder of the recipes in the user's files (EDIT-FORMAT §1). */
        const val FOLDER = "/.nextcloud-photos/edits"

        /** The recipe of the photo with Nextcloud file id [fileId]. */
        fun path(fileId: Long) = "$FOLDER/$fileId.json"

        /** The file id of a recipe's file name (`<fileId>.json`); null for other files. */
        fun fileIdOf(name: String): Long? = name.removeSuffix(".json").takeIf { name.endsWith(".json") }?.toLongOrNull()

        private const val FORMAT = "format"
        private const val VERSION = "version"
        private const val UPDATED_AT = "updatedAt"
        private const val ORIGINAL = "original"
        private const val GEOMETRY = "geometry"
        private const val ADJUSTMENTS = "adjustments"
        private const val ROTATION = "rotation"
        private const val STRAIGHTEN = "straighten"
        private const val FLIPPED = "flipped"
        private const val ASPECT = "aspect"
        private const val ASPECT_LOCKED = "aspectLocked"
        private const val CROP = "crop"
        private const val DIGEST_BYTES = 6
        private val HEADER_KEYS = setOf(FORMAT, VERSION, UPDATED_AT, ORIGINAL)
        private val GEOMETRY_KEYS = setOf(ROTATION, STRAIGHTEN, FLIPPED, ASPECT, ASPECT_LOCKED, CROP)
        private val EMPTY = JsonObject(emptyMap())

        /** Keys and adjustments that only version 2 has (EDIT-FORMAT §3.1). */
        private val VERSION_2_KEYS = setOf("curves", "colorMixer", "masks", "retouch")
        private val VERSION_2_ADJUSTMENTS = setOf("noiseReduction", "colorNoiseReduction")
        private val VERSION_2_RAW = setOf("colorNoiseReduction", "detail")

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }
        private val compact = Json

        /**
         * Reads a recipe's file tolerantly, as iOS `EditRecipe.decode`: unknown keys are kept, broken values fall
         * back to unchanged, ranges are clamped. A newer format is reported as such, not as a broken file.
         */
        @Suppress("ReturnCount")
        fun decode(text: String): Result {
            val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                ?: return Result.Failed(Failure.NotARecipe)
            if (root[FORMAT].string() != FORMAT_NAME) return Result.Failed(Failure.NotARecipe)
            val version = root[VERSION].int() ?: return Result.Failed(Failure.NotARecipe)
            if (version > CURRENT_VERSION) return Result.Failed(Failure.NewerFormat(version))
            return Result.Read(
                EditRecipe(
                    edits = readEdits(root),
                    updatedAt = root[UPDATED_AT].string()?.let(::parseTime) ?: Instant.EPOCH,
                    original = (root[ORIGINAL] as? JsonObject)?.let(::readOriginal),
                    version = version,
                    source = root,
                ),
            )
        }

        /** [decode] for callers that only need the recipe; null for anything that is not one this app applies. */
        fun decodeOrNull(text: String): EditRecipe? = (decode(text) as? Result.Read)?.recipe

        /** What [decode] found. */
        sealed interface Result {
            data class Read(val recipe: EditRecipe) : Result

            data class Failed(val failure: Failure) : Result
        }

        @Suppress("CyclomaticComplexMethod") // one tolerant read per key
        private fun readEdits(root: JsonObject): PhotoEdits {
            var edits = PhotoEdits()
            (root[GEOMETRY] as? JsonObject)?.let { geometry ->
                val turns = geometry[ROTATION].int() ?: 0
                edits = edits.copy(
                    rotation = ((turns % PhotoEdits.QUARTER_TURNS) + PhotoEdits.QUARTER_TURNS) %
                        PhotoEdits.QUARTER_TURNS,
                    straighten = (geometry[STRAIGHTEN].double() ?: 0.0)
                        .coerceIn(-PhotoEdits.MAX_STRAIGHTEN, PhotoEdits.MAX_STRAIGHTEN),
                    flipped = geometry[FLIPPED].bool() ?: false,
                    // An aspect this version does not know is a free crop (as iOS).
                    aspect = geometry[ASPECT].string()?.let { CropAspect.of(it) ?: CropAspect.FREE }
                        ?: CropAspect.ORIGINAL,
                    aspectLocked = geometry[ASPECT_LOCKED].bool() ?: false,
                    crop = (geometry[CROP] as? JsonObject)?.let { crop ->
                        CropRect.sanitized(
                            CropRect(
                                x = crop["x"].double() ?: 0.0,
                                y = crop["y"].double() ?: 0.0,
                                width = crop["width"].double() ?: 1.0,
                                height = crop["height"].double() ?: 1.0,
                            ),
                        )
                    },
                )
            }
            (root[ADJUSTMENTS] as? JsonObject)?.let { values ->
                Adjustment.entries.forEach { adjustment ->
                    values[adjustment.key].double()?.let { edits = edits.with(adjustment, it) }
                }
            }
            return edits
        }

        private fun readOriginal(json: JsonObject): Original? = json["name"].string()?.let { name ->
            Original(name, json["etag"].string(), json["width"].int(), json["height"].int())
        }

        private fun versionOf(root: Map<String, JsonElement>): Int {
            val adjustments = root[ADJUSTMENTS] as? JsonObject ?: EMPTY
            val raw = root["raw"] as? JsonObject ?: EMPTY
            val usesVersion2 = VERSION_2_KEYS.any { root[it]?.isEmptyValue() == false } ||
                VERSION_2_ADJUSTMENTS.any { key -> adjustments[key].double().let { it != null && it != 0.0 } } ||
                VERSION_2_RAW.any { key -> raw[key].double() != null }
            return if (usesVersion2) CURRENT_VERSION else 1
        }

        /** ISO 8601 in UTC without fractions: iOS's `.iso8601` dates cannot read fractions of seconds. */
        fun formatTime(time: Instant): String =
            DateTimeFormatter.ISO_INSTANT.format(time.truncatedTo(ChronoUnit.SECONDS))

        fun parseTime(text: String): Instant? = runCatching { Instant.parse(text) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()

        private fun JsonElement.isEmptyValue(): Boolean = when (this) {
            JsonNull -> true
            is JsonObject -> isEmpty()
            is JsonArray -> isEmpty()
            is JsonPrimitive -> false
        }

        // Values of the wrong type are "unchanged" (as iOS's `try?` decoding): a number in quotes is not a number.
        private fun JsonElement?.primitive() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }
        private fun JsonElement?.string(): String? = primitive()?.takeIf { it.isString }?.content
        private fun JsonElement?.double(): Double? =
            primitive()?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
        private fun JsonElement?.int(): Int? = primitive()?.takeUnless { it.isString }?.let { value ->
            value.intOrNull ?: value.doubleOrNull?.takeIf { it.isFinite() && it % 1.0 == 0.0 }?.toInt()
        }
        private fun JsonElement?.bool(): Boolean? = primitive()?.takeUnless { it.isString }?.booleanOrNull
    }
}
