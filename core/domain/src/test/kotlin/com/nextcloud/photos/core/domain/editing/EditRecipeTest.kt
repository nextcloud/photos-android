/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The shared recipe format (SPEC §7.16, photos-apple `docs/EDIT-FORMAT.md`), with the cases of photos-apple
 * `EditRecipeTests` and the examples of EDIT-FORMAT.md.
 */
class EditRecipeTest {
    private val date = Instant.ofEpochSecond(1_800_000_000)

    /** iOS `EditRecipeTests.sample`, as the iOS app writes it (`encoded()`). */
    private val iosSample = """
        {
          "adjustments" : { "autoEnhance" : true, "contrast" : 1.1, "exposure" : 0.4 },
          "filter" : "noir",
          "format" : "nextcloud-photos-edit",
          "geometry" : {
            "aspect" : "4:3", "aspectLocked" : true,
            "crop" : { "height" : 1, "width" : 0.8, "x" : 0.1, "y" : 0 },
            "flipped" : true, "rotation" : 1, "straighten" : 2.5
          },
          "live" : { "effect" : "bounce", "keyFrameTime" : 1.2 },
          "original" : { "etag" : "abc", "height" : 3024, "name" : "IMG_1234.HEIC", "width" : 4032 },
          "raw" : { "exposure" : 0.5, "highlightRecovery" : true, "shadowBoost" : 0, "temperature" : 5200 },
          "updatedAt" : "2027-01-15T08:00:00Z",
          "version" : 1
        }
    """.trimIndent()

    /** The full example of EDIT-FORMAT.md §3. */
    private val formatExample = """
        {
          "format": "nextcloud-photos-edit",
          "version": 2,
          "updatedAt": "2026-11-26T10:00:00Z",
          "original": { "name": "IMG_1234.HEIC", "etag": "…", "width": 4032, "height": 3024 },
          "geometry": { "rotation": 1, "straighten": 2.5, "flipped": true, "aspect": "4:3", "aspectLocked": true,
                        "crop": { "x": 0.1, "y": 0, "width": 0.8, "height": 1 } },
          "adjustments": { "autoEnhance": true, "exposure": 0.4, "contrast": 1.1, "noiseReduction": 0.3,
                           "colorNoiseReduction": 0.5 },
          "curves": { "rgb": [[0, 0], [0.25, 0.2], [0.75, 0.82], [1, 1]], "blue": [[0, 0.05], [1, 1]] },
          "colorMixer": { "blue": { "saturation": 0.3, "luminance": -0.2 }, "orange": { "hue": -0.1 } },
          "masks": [ { "target": "sky", "adjustments": { "exposure": -0.4, "saturation": 1.2 } },
                     { "target": "people", "inverted": true, "adjustments": { "warmth": 0.2 } } ],
          "filter": "noir",
          "raw": { "exposure": 0.5, "temperature": 5200, "highlightRecovery": true, "colorNoiseReduction": 0.4,
                   "detail": 0.6 },
          "live": { "effect": "bounce", "keyFrameTime": 1.2 }
        }
    """.trimIndent()

    private fun read(text: String): EditRecipe = (EditRecipe.decode(text) as EditRecipe.Companion.Result.Read).recipe

    private fun failure(text: String) = (EditRecipe.decode(text) as EditRecipe.Companion.Result.Failed).failure

    private fun parse(text: String) = Json.parseToJsonElement(text).jsonObject

    /** The same JSON for a reader: numbers compared by value (`1` and `1.0` are the same number). */
    private fun semantic(element: JsonElement): Any? = when (element) {
        is JsonObject -> element.mapValues { semantic(it.value) }
        is JsonArray -> element.map(::semantic)
        is JsonPrimitive -> if (element.isString) element.content else element.doubleOrNull ?: element.content
    }

    @Test
    fun readsTheIosSample() {
        val recipe = read(iosSample)
        val edits = recipe.edits
        assertEquals(1, edits.rotation)
        assertEquals(2.5, edits.straighten, 0.0)
        assertTrue(edits.flipped)
        assertEquals(CropAspect.FOUR_THREE, edits.aspect)
        assertTrue(edits.aspectLocked)
        assertEquals(CropRect(0.1, 0.0, 0.8, 1.0), edits.crop)
        assertEquals(0.4, edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(1.1, edits[Adjustment.CONTRAST], 0.0)
        assertEquals(1.0, edits[Adjustment.SATURATION], 0.0)
        assertEquals(Instant.parse("2027-01-15T08:00:00Z"), recipe.updatedAt)
        assertEquals(EditRecipe.Original("IMG_1234.HEIC", "abc", 4032, 3024), recipe.original)
    }

    /** What this app does not know (auto-enhance, the filter, RAW and Live settings) is written back unchanged. */
    @Test
    fun roundTripKeepsWhatItDoesNotKnow() {
        val recipe = read(iosSample)
        assertEquals(semantic(parse(iosSample)), semantic(parse(recipe.encode())))
        val again = read(recipe.encode())
        assertEquals(recipe.edits, again.edits)
        assertEquals(recipe.updatedAt, again.updatedAt)
    }

    @Test
    fun formatExampleKeepsVersion2() {
        val recipe = read(formatExample)
        assertEquals(2, recipe.version)
        assertEquals(2, recipe.requiredVersion)
        val written = parse(recipe.edited(recipe.edits.with(Adjustment.EXPOSURE, 0.6), date).encode())
        assertEquals(2, written["version"]!!.jsonPrimitive.content.toInt())
        // Everything of version 2 is kept as it was.
        val source = parse(formatExample)
        for (key in listOf("curves", "colorMixer", "masks", "raw", "live", "filter", "original")) {
            assertEquals(key, semantic(source[key]!!), semantic(written[key]!!))
        }
        val adjustments = written["adjustments"]!!.jsonObject
        assertEquals(JsonPrimitive(0.6), adjustments["exposure"])
        assertEquals(JsonPrimitive(0.3), adjustments["noiseReduction"])
        assertEquals(JsonPrimitive(true), adjustments["autoEnhance"])
        assertEquals(2, written["masks"]!!.jsonArray.size)
    }

    @Test
    fun formatExamplesOfSection8() {
        val rotation = read(
            """
            { "format": "nextcloud-photos-edit", "version": 1, "updatedAt": "2026-11-26T09:00:00Z",
              "original": { "name": "IMG_0042.JPG", "etag": "a1b2", "width": 4032, "height": 3024 },
              "geometry": { "rotation": 1 }, "adjustments": {} }
            """.trimIndent(),
        )
        assertEquals(PhotoEdits(rotation = 1), rotation.edits)
        assertEquals(1, rotation.requiredVersion)
        val portrait = read(
            """
            { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T09:05:00Z",
              "geometry": { "crop": { "x": 0.1, "y": 0.05, "width": 0.8, "height": 0.9 } },
              "adjustments": { "vibrance": 0.2 },
              "curves": { "rgb": [[0, 0], [0.25, 0.22], [0.75, 0.79], [1, 1]] },
              "masks": [ { "target": "subject", "adjustments": { "exposure": 0.25 } },
                         { "target": "background", "adjustments": { "exposure": -0.2, "saturation": 0.85 } } ] }
            """.trimIndent(),
        )
        assertEquals(CropRect(0.1, 0.05, 0.8, 0.9), portrait.edits.crop)
        assertEquals(0.2, portrait.edits[Adjustment.VIBRANCE], 0.0)
        assertEquals(2, portrait.requiredVersion)
    }

    /** iOS `writesOnlyChangedValues`: the file stays small and its meaning does not depend on defaults. */
    @Test
    fun writesOnlyChangedValues() {
        val json = EditRecipe(PhotoEdits().with(Adjustment.EXPOSURE, 0.3), updatedAt = date).encode()
        assertTrue(json.contains("\"format\": \"nextcloud-photos-edit\""))
        assertTrue(json.contains("\"version\": 1"))
        assertTrue(json.contains("\"exposure\": 0.3"))
        for (absent in listOf("contrast", "saturation", "filter", "raw", "live", "crop", "rotation")) {
            assertFalse(absent, json.contains("\"$absent\""))
        }
        assertTrue(json.toByteArray().size < 400)
    }

    /** iOS reads dates with `.iso8601`, which has no fractions of seconds. */
    @Test
    fun writesDatesInSecondsUtc() {
        val recipe = EditRecipe().edited(PhotoEdits(rotation = 2), Instant.parse("2026-12-09T10:11:12.345Z"))
        assertEquals("2026-12-09T10:11:12Z", parse(recipe.encode())["updatedAt"]!!.jsonPrimitive.content)
    }

    @Test
    fun aNewerFormatIsReportedNotMisread() {
        val newer = """{"format": "nextcloud-photos-edit", "version": 7, "geometry": {"rotation": 1}}"""
        assertEquals(EditRecipe.Failure.NewerFormat(7), failure(newer))
        assertEquals(EditRecipe.Failure.NotARecipe, failure("""{"hello": 1}"""))
        assertEquals(EditRecipe.Failure.NotARecipe, failure("not json"))
        assertEquals(EditRecipe.Failure.NotARecipe, failure("""{"format": "nextcloud-photos-edit"}"""))
        assertNull(EditRecipe.decodeOrNull(newer))
    }

    /** iOS `toleratesUnknownAndBrokenValues`: settings this version does not know are left out. */
    @Test
    fun toleratesUnknownAndBrokenValues() {
        val recipe = read(
            """
            {"format": "nextcloud-photos-edit", "version": 1, "updatedAt": "2026-11-25T10:00:00Z",
             "geometry": {"rotation": 6, "straighten": 99, "crop": {"x": -0.5, "y": 0.2, "width": 3, "height": 0.001}},
             "adjustments": {"exposure": 0.2, "clarity": 0.9, "contrast": "high"},
             "filter": "sepia-future", "live": {"effect": "portal", "keyFrameTime": -3},
             "raw": {"exposure": "x", "temperature": 4000}, "somethingNew": {"a": 1}}
            """.trimIndent(),
        )
        assertEquals(2, recipe.edits.rotation)
        assertEquals(45.0, recipe.edits.straighten, 0.0)
        assertEquals(0.2, recipe.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(1.0, recipe.edits[Adjustment.CONTRAST], 0.0)
        val crop = recipe.edits.crop!!
        assertEquals(0.0, crop.x, 0.0)
        assertEquals(1.0, crop.width, 0.0)
        assertEquals(CropRect.MINIMUM_SIDE, crop.height, 1e-9)
        assertTrue(crop.y <= 1 - crop.height)
        // Kept for the apps that know them.
        val written = parse(recipe.encode())
        assertEquals(JsonPrimitive(0.9), written["adjustments"]!!.jsonObject["clarity"])
        assertEquals(JsonPrimitive("sepia-future"), written["filter"])
        assertEquals(parse("""{"a": 1}"""), written["somethingNew"])
    }

    @Test
    fun valuesAreClampedToTheirRange() {
        val recipe = read(
            """{"format": "nextcloud-photos-edit", "version": 1,
               "adjustments": {"exposure": 7, "contrast": 0.1, "saturation": "2", "tint": -3}}""",
        )
        assertEquals(2.0, recipe.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0.5, recipe.edits[Adjustment.CONTRAST], 0.0)
        assertEquals(1.0, recipe.edits[Adjustment.SATURATION], 0.0)
        assertEquals(-1.0, recipe.edits[Adjustment.TINT], 0.0)
        assertEquals(Instant.EPOCH, recipe.updatedAt)
    }

    @Test
    fun anUnknownAspectIsAFreeCrop() {
        val recipe = read("""{"format": "nextcloud-photos-edit", "version": 1, "geometry": {"aspect": "5:4"}}""")
        assertEquals(CropAspect.FREE, recipe.edits.aspect)
    }

    /** Neutral values that were written are removed when the slider goes back. */
    @Test
    fun neutralValuesAreRemoved() {
        val recipe = read(iosSample)
        val back = recipe.edited(recipe.edits.with(Adjustment.EXPOSURE, 0.0).copy(rotation = 0), date)
        val written = parse(back.encode())
        assertFalse(written["adjustments"]!!.jsonObject.containsKey("exposure"))
        assertFalse(written["geometry"]!!.jsonObject.containsKey("rotation"))
    }

    /** iOS `digestDependsOnlyOnTheLook`. */
    @Test
    fun digestDependsOnlyOnTheLook() {
        val a = read(iosSample)
        val b = a.copy(updatedAt = Instant.now(), original = null, source = JsonObject(a.source - "original"))
        assertEquals(a.renderingDigest, b.renderingDigest)
        assertEquals(12, a.renderingDigest.length)
        val c = a.copy(edits = a.edits.with(Adjustment.EXPOSURE, 0.5))
        assertNotEquals(a.renderingDigest, c.renderingDigest)
    }

    @Test
    fun identity() {
        assertTrue(EditRecipe().isIdentity)
        assertFalse(EditRecipe(PhotoEdits(rotation = 1)).isIdentity)
        // A look this app does not render is still an edit.
        assertFalse(read("""{"format": "nextcloud-photos-edit", "version": 1, "filter": "mono"}""").isIdentity)
        assertTrue(
            read("""{"format": "nextcloud-photos-edit", "version": 1, "geometry": {}, "adjustments": {}}""").isIdentity,
        )
    }

    @Test
    fun pathsByFileId() {
        assertEquals("/.nextcloud-photos/edits/4711.json", EditRecipe.path(4711))
        assertEquals(4711L, EditRecipe.fileIdOf("4711.json"))
        assertNull(EditRecipe.fileIdOf("notes.txt"))
        assertNull(EditRecipe.fileIdOf("abc.json"))
    }
}
