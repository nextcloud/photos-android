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
 * [source] and replaces only the keys of [edits], so what this app does not know (RAW and Live settings
 * of the iOS app, keys of a newer version) is kept as it is (EDIT-FORMAT §7.4).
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
        writeLook(root)
        writeRetouch(root)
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

    /** The filter, curves, colour mixer and masks: only what changes something (as iOS `encode(to:)`). */
    private fun writeLook(root: MutableMap<String, JsonElement>) {
        root.remove(FILTER)
        root.remove(CURVES)
        root.remove(COLOR_MIXER)
        writeMasks(root)
        // A filter of a newer app is kept for the apps that know it, until another one is chosen.
        val unknownFilter = source[FILTER].string()?.takeIf {
            it != PhotoFilter.NONE.key &&
                PhotoFilter.of(it) == PhotoFilter.NONE
        }
        when {
            edits.filter != PhotoFilter.NONE -> root[FILTER] = JsonPrimitive(edits.filter.key)
            unknownFilter != null -> root[FILTER] = JsonPrimitive(unknownFilter)
        }
        if (!edits.curves.isIdentity) {
            root[CURVES] = JsonObject(
                CurveChannel.entries.filter { !edits.curves[it].isIdentity }.associate { channel ->
                    channel.key to JsonArray(
                        edits.curves[channel].points.map {
                            JsonArray(listOf(JsonPrimitive(it.x), JsonPrimitive(it.y)))
                        },
                    )
                },
            )
        }
        if (!edits.colorMixer.isIdentity) {
            root[COLOR_MIXER] = JsonObject(
                ColorBand.entries.filter { !edits.colorMixer[it].isIdentity }.associate { band ->
                    val adjustment = edits.colorMixer[band]
                    val fields = mutableMapOf<String, JsonElement>()
                    if (adjustment.hue != 0.0) fields[HUE] = JsonPrimitive(adjustment.hue)
                    if (adjustment.saturation != 0.0) fields[SATURATION] = JsonPrimitive(adjustment.saturation)
                    if (adjustment.luminance != 0.0) fields[LUMINANCE] = JsonPrimitive(adjustment.luminance)
                    band.key to JsonObject(fields.toSortedMap())
                }.toSortedMap(),
            )
        }
    }

    /**
     * The masks (EDIT-FORMAT §3.2): as they were read when they are unchanged (so what a newer app wrote into them — a
     * kind of mask this app does not know, keys of its own — stays), else written anew, in their order.
     */
    private fun writeMasks(root: MutableMap<String, JsonElement>) {
        val masks = edits.normalized.masks
        if (masks == readMasks(source[MASKS])) return
        root.remove(MASKS)
        if (masks.isEmpty()) return
        root[MASKS] = JsonArray(
            masks.map { mask ->
                val fields = sortedMapOf<String, JsonElement>(TARGET to JsonPrimitive(mask.target.key))
                if (mask.inverted) fields[INVERTED] = JsonPrimitive(true)
                fields[ADJUSTMENTS] = JsonObject(
                    MaskAdjustment.ADJUSTMENTS.filter { mask[it] != it.neutral }
                        .associate { it.key to JsonPrimitive(mask[it]) }
                        .toSortedMap(),
                )
                JsonObject(fields)
            },
        )
    }

    /**
     * The removed objects (EDIT-FORMAT §4.9): as they were read when they are unchanged (so a kind of stroke a newer
     * app knows stays), else written anew in their order; no `retouch` without strokes (as iOS).
     */
    private fun writeRetouch(root: MutableMap<String, JsonElement>) {
        val strokes = edits.retouch
        if (strokes == RetouchStroke.strokesOf(source[RETOUCH]) && (strokes.isNotEmpty() || hasUnknownStrokes())) {
            return
        }
        root.remove(RETOUCH)
        if (strokes.isEmpty()) return
        val old = (source[RETOUCH] as? JsonObject) ?: EMPTY
        root[RETOUCH] = JsonObject((old + (STROKES to JsonArray(strokes.map { it.toJson() }))).toSortedMap())
    }

    /** The stored `retouch` has strokes this version does not know (a newer app's): kept until something changes. */
    private fun hasUnknownStrokes(): Boolean =
        ((source[RETOUCH] as? JsonObject)?.get(STROKES) as? JsonArray).orEmpty().any { RetouchStroke.of(it) == null }

    /**
     * The look of this edit (docs/EDIT-FORMAT.md §5, as iOS `EditRecipe.look`): colour, tone, curves, colour mixer,
     * masks, noise reduction, filter and RAW settings, without the geometry, the Live Photo effect, removed objects and
     * the original's description. What a preset keeps and Copy Edits copies.
     */
    val look: EditRecipe
        get() {
            val json = toJson()
            val kept = json.filterKeys { it in LOOK_KEYS || it == RAW || it == FORMAT || it == UPDATED_AT }
            return EditRecipe(edits = edits.withoutGeometry(), updatedAt = updatedAt, source = JsonObject(kept))
        }

    /** The look has something to apply. */
    val hasLook: Boolean get() = !look.isIdentity

    /**
     * This edit with its look replaced by [look]'s (a preset, Paste Edits): the photo keeps its own crop, turns,
     * straighten, mirror, Live Photo effect, removed objects and RAW settings (this app develops no RAW).
     */
    fun withLook(look: EditRecipe): EditRecipe {
        val lookJson = look.toJson()
        val merged = source.filterKeys { it !in LOOK_KEYS } + lookJson.filterKeys { it in LOOK_KEYS }
        return copy(edits = edits.withLookOf(look.edits), source = JsonObject(merged))
    }

    private fun adjustmentsJson(old: JsonObject): JsonObject {
        val fields = (old - Adjustment.entries.map { it.key }.toSet() - AUTO_ENHANCE).toMutableMap()
        if (edits.autoEnhance) fields[AUTO_ENHANCE] = JsonPrimitive(true)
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
        private const val AUTO_ENHANCE = "autoEnhance"
        private const val ROTATION = "rotation"
        private const val STRAIGHTEN = "straighten"
        private const val FLIPPED = "flipped"
        private const val ASPECT = "aspect"
        private const val ASPECT_LOCKED = "aspectLocked"
        private const val CROP = "crop"
        private const val FILTER = "filter"
        private const val CURVES = "curves"
        private const val COLOR_MIXER = "colorMixer"
        private const val MASKS = "masks"
        private const val RETOUCH = "retouch"
        private const val STROKES = "strokes"
        private const val TARGET = "target"
        private const val INVERTED = "inverted"
        private const val RAW = "raw"
        private const val HUE = "hue"
        private const val SATURATION = "saturation"
        private const val LUMINANCE = "luminance"

        /** What a look is made of (EDIT-FORMAT §5): replaced as a whole by a preset or Paste Edits. */
        private val LOOK_KEYS = setOf(ADJUSTMENTS, FILTER, CURVES, COLOR_MIXER, MASKS)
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
                edits = edits.copy(autoEnhance = values[AUTO_ENHANCE].bool() ?: false)
                Adjustment.entries.forEach { adjustment ->
                    values[adjustment.key].double()?.let { edits = edits.with(adjustment, it) }
                }
            }
            // A filter this version does not know shows the photo without it (as iOS).
            root[FILTER].string()?.let { edits = edits.copy(filter = PhotoFilter.of(it)) }
            (root[CURVES] as? JsonObject)?.let { edits = edits.copy(curves = readCurves(it)) }
            (root[COLOR_MIXER] as? JsonObject)?.let { edits = edits.copy(colorMixer = readMixer(it)) }
            edits = edits.copy(masks = readMasks(root[MASKS]))
            edits = edits.copy(retouch = RetouchStroke.strokesOf(root[RETOUCH]))
            return edits
        }

        /**
         * The masks of a recipe (as iOS): a mask of a kind this version does not know is left out (the others still
         * apply), as is a mask without adjustments; at most [MaskAdjustment.MAXIMUM].
         */
        private fun readMasks(json: JsonElement?): List<MaskAdjustment> =
            (json as? JsonArray).orEmpty().mapNotNull(::readMask).filter { !it.isIdentity }
                .take(MaskAdjustment.MAXIMUM)

        private fun readMask(element: JsonElement): MaskAdjustment? {
            val fields = element as? JsonObject ?: return null
            val target = MaskTarget.of(fields[TARGET].string()) ?: return null
            var mask = MaskAdjustment(target, inverted = fields[INVERTED].bool() ?: false)
            val values = fields[ADJUSTMENTS] as? JsonObject ?: return mask
            MaskAdjustment.ADJUSTMENTS.forEach { adjustment ->
                values[adjustment.key].double()?.let { mask = mask.with(adjustment, it) }
            }
            return mask
        }

        private fun readCurves(json: JsonObject): ToneCurves {
            var curves = ToneCurves()
            CurveChannel.entries.forEach { channel ->
                val pairs = json[channel.key] as? JsonArray ?: return@forEach
                val points = pairs.mapNotNull { pair ->
                    val values = (pair as? JsonArray)?.takeIf { it.size >= 2 } ?: return@mapNotNull null
                    val x = values[0].double() ?: return@mapNotNull null
                    val y = values[1].double() ?: return@mapNotNull null
                    CurvePoint(x, y)
                }
                curves = curves.with(channel, ToneCurve.of(points))
            }
            return curves
        }

        private fun readMixer(json: JsonObject): ColorMixer {
            var mixer = ColorMixer()
            ColorBand.entries.forEach { band ->
                val values = json[band.key] as? JsonObject ?: return@forEach
                val adjustment = BandAdjustment(
                    hue = values[HUE].double() ?: 0.0,
                    saturation = values[SATURATION].double() ?: 0.0,
                    luminance = values[LUMINANCE].double() ?: 0.0,
                ).clamped()
                mixer = mixer.with(band, adjustment)
            }
            return mixer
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
