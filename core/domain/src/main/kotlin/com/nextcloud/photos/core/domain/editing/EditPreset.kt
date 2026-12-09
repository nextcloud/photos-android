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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * A saved look (SPEC §7.16, as iOS `EditPreset`, docs/EDIT-FORMAT.md §5): built in, or made by the user from an edit
 * and kept in their files with the iOS app's presets (`/.nextcloud-photos/edit-presets.json`).
 *
 * @param recipe the look only ([EditRecipe.look]): applying it keeps the photo's crop and turns
 * @param deleted removed; kept as a marker so the removal reaches the user's other devices
 */
data class EditPreset(
    val id: String,
    val name: String,
    val recipe: EditRecipe,
    val updatedAt: Instant,
    val deleted: Boolean = false,
) {
    val isBuiltIn: Boolean get() = id.startsWith(BUILT_IN_PREFIX)

    /** The built-in preset of this id, or null for one of the user's. */
    val builtIn: BuiltInPreset? get() = BuiltInPreset.entries.firstOrNull { it.id == id }

    companion object {
        const val BUILT_IN_PREFIX = "builtin."

        /** A new preset of the user's with the look of [recipe], made at [now]. */
        fun create(name: String, recipe: EditRecipe, now: Instant) = EditPreset(
            id = UUID.randomUUID().toString().uppercase(),
            name = name,
            recipe = recipe.look,
            updatedAt = now.truncatedTo(ChronoUnit.MILLIS),
        )

        /** The removal of the preset [id] at [now]. */
        fun removal(id: String, now: Instant) =
            EditPreset(id, "", EditRecipe(), now.truncatedTo(ChronoUnit.MILLIS), deleted = true)

        /**
         * Two lists of presets as one (as iOS `EditPresetLibrary.merge`): for each preset the later change wins (a
         * removal too; on a tie the first list's). Oldest first.
         */
        fun merge(local: List<EditPreset>, remote: List<EditPreset>): List<EditPreset> {
            val byId = linkedMapOf<String, EditPreset>()
            for (preset in local + remote) {
                val known = byId[preset.id]
                if (known != null && known.updatedAt >= preset.updatedAt) continue
                byId[preset.id] = preset
            }
            return byId.values.sortedBy { it.updatedAt }
        }
    }
}

/**
 * The presets the app comes with, with the iOS app's ids and values (`EditPreset.BuiltIn`), so a built-in preset looks
 * the same on both. Their names are shown in the user's language by each app.
 *
 * @param needsMasks the look works with masks (sky, subject), which this app does not render yet
 */
@Suppress("MagicNumber") // the looks themselves, as iOS
enum class BuiltInPreset(val key: String, val needsMasks: Boolean = false) {
    VIVID("vivid"),
    WARM("warm"),
    COOL("cool"),
    MATTE("matte"),
    BLACK_AND_WHITE("blackAndWhite"),
    DRAMATIC_SKY("dramaticSky", needsMasks = true),
    PORTRAIT("portrait", needsMasks = true),
    NIGHT("night"),
    ;

    val id: String get() = EditPreset.BUILT_IN_PREFIX + key

    val recipe: EditRecipe
        get() {
            var edits = PhotoEdits()
            var masks: JsonArray? = null
            when (this) {
                VIVID -> edits = edits.with(Adjustment.VIBRANCE, 0.35).with(Adjustment.CONTRAST, 1.06)
                    .copy(curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.0, 0.25 to 0.22, 0.75 to 0.79, 1.0 to 1.0)))

                WARM -> edits = edits.with(Adjustment.WARMTH, 0.3).copy(
                    colorMixer = ColorMixer()
                        .with(ColorBand.ORANGE, BandAdjustment(saturation = 0.12, luminance = 0.08))
                        .with(ColorBand.YELLOW, BandAdjustment(saturation = 0.1)),
                )

                COOL -> edits = edits.with(Adjustment.WARMTH, -0.25).copy(
                    colorMixer = ColorMixer()
                        .with(ColorBand.BLUE, BandAdjustment(saturation = 0.15, luminance = -0.05))
                        .with(ColorBand.AQUA, BandAdjustment(saturation = 0.1)),
                )

                MATTE -> edits = edits.with(Adjustment.SATURATION, 0.9)
                    .copy(curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.08, 0.5 to 0.5, 1.0 to 0.94)))

                BLACK_AND_WHITE -> edits = edits.with(Adjustment.SATURATION, 0.0).with(Adjustment.CONTRAST, 1.12)
                    .copy(curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.02, 0.3 to 0.25, 0.7 to 0.76, 1.0 to 1.0)))

                DRAMATIC_SKY -> masks = JsonArray(
                    listOf(mask("sky", "exposure" to -0.45, "contrast" to 1.15, "saturation" to 1.2)),
                )

                PORTRAIT -> masks = JsonArray(
                    listOf(
                        mask("subject", "exposure" to 0.25, "vibrance" to 0.15),
                        mask("background", "exposure" to -0.2, "saturation" to 0.85),
                    ),
                )

                NIGHT -> edits = edits.with(Adjustment.NOISE_REDUCTION, 0.45)
                    .with(Adjustment.COLOR_NOISE_REDUCTION, 0.7)
                    .with(Adjustment.SHADOWS, 0.25)
                    .with(Adjustment.HIGHLIGHTS, 0.85)
            }
            val source = masks?.let { JsonObject(mapOf("masks" to it)) } ?: JsonObject(emptyMap())
            return EditRecipe(edits = edits, source = source)
        }

    val preset: EditPreset get() = EditPreset(id, key, recipe, Instant.EPOCH)

    private fun mask(target: String, vararg values: Pair<String, Double>) = JsonObject(
        mapOf(
            "target" to JsonPrimitive(target),
            "adjustments" to JsonObject(values.associate { it.first to JsonPrimitive(it.second) }),
        ),
    )
}

/**
 * The file of the user's presets, `/.nextcloud-photos/edit-presets.json` (docs/EDIT-FORMAT.md §5, as iOS
 * `EditPresetFile`): dates with milliseconds, removed presets as markers.
 */
object EditPresetFile {
    const val PATH = "/.nextcloud-photos/edit-presets.json"
    const val FORMAT_NAME = "nextcloud-photos-edit-presets"
    const val VERSION = 1

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    private val millis = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /** The presets of a file; null when it is not a presets file this app reads (another format, a newer version). */
    @Suppress("ReturnCount")
    fun decode(text: String): List<EditPreset>? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        if ((root["format"] as? JsonPrimitive)?.content != FORMAT_NAME) return null
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: return null
        if (version > VERSION) return null
        val presets = root["presets"] as? JsonArray ?: return null
        return presets.mapNotNull { (it as? JsonObject)?.let(::readPreset) }
    }

    @Suppress("ReturnCount") // each required field
    private fun readPreset(json: JsonObject): EditPreset? {
        val id = json["id"].text() ?: return null
        val updatedAt = json["updatedAt"].text()?.let(EditRecipe::parseTime) ?: return null
        if ((json["deleted"] as? JsonPrimitive)?.booleanOrNull == true) {
            return EditPreset(id, "", EditRecipe(), updatedAt, deleted = true)
        }
        val name = json["name"].text() ?: return null
        val recipe = (json["recipe"] as? JsonObject)?.let { EditRecipe.decodeOrNull(it.toString()) } ?: return null
        return EditPreset(id, name, recipe, updatedAt)
    }

    /** The file of [presets] (removed ones as markers), sorted keys as the iOS app writes it. */
    fun encode(presets: List<EditPreset>): String {
        val list = presets.map { preset ->
            val fields = sortedMapOf<String, JsonElement>(
                "id" to JsonPrimitive(preset.id),
                "updatedAt" to JsonPrimitive(formatTime(preset.updatedAt)),
            )
            if (preset.deleted) {
                fields["deleted"] = JsonPrimitive(true)
            } else {
                fields["name"] = JsonPrimitive(preset.name)
                fields["recipe"] = preset.recipe.toJson()
            }
            JsonObject(fields)
        }
        val root = sortedMapOf<String, JsonElement>(
            "format" to JsonPrimitive(FORMAT_NAME),
            "presets" to JsonArray(list),
            "version" to JsonPrimitive(VERSION),
        )
        return json.encodeToString(JsonElement.serializer(), JsonObject(root))
    }

    /** ISO 8601 in UTC with milliseconds: two devices changing a preset in one second still tell which was later. */
    fun formatTime(time: Instant): String = millis.format(time.truncatedTo(ChronoUnit.MILLIS))

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}
