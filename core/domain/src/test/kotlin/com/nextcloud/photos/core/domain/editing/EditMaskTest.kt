/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Masks (SPEC §7.16, docs/EDIT-FORMAT.md §3.2 and §4.6, as iOS `MaskAdjustment`, `EditMasks`). */
class EditMaskTest {
    private val date = Instant.ofEpochSecond(1_800_000_000)

    private fun read(text: String) = EditRecipe.decodeOrNull(text)!!

    /** The portrait example of EDIT-FORMAT §8. */
    private val portrait = """
        { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T09:05:00Z",
          "geometry": { "crop": { "x": 0.1, "y": 0.05, "width": 0.8, "height": 0.9 } },
          "adjustments": { "vibrance": 0.2 },
          "curves": { "rgb": [[0, 0], [0.25, 0.22], [0.75, 0.79], [1, 1]] },
          "masks": [ { "target": "subject", "adjustments": { "exposure": 0.25 } },
                     { "target": "background", "adjustments": { "exposure": -0.2, "saturation": 0.85, "warmth": -0.2 } } ] }
    """.trimIndent()

    @Test
    fun readsTheMasksOfTheFormatExample() {
        val masks = read(portrait).edits.masks
        assertEquals(
            listOf(
                MaskAdjustment(MaskTarget.SUBJECT).with(Adjustment.EXPOSURE, 0.25),
                MaskAdjustment(MaskTarget.BACKGROUND)
                    .with(Adjustment.EXPOSURE, -0.2)
                    .with(Adjustment.SATURATION, 0.85)
                    .with(Adjustment.WARMTH, -0.2),
            ),
            masks,
        )
    }

    /** Unknown kinds and masks without adjustments are left out, the rest applies; at most 8 (as iOS). */
    @Test
    fun readsTolerantly() {
        val many = (1..10).joinToString(",") { """{ "target": "sky", "adjustments": { "exposure": 0.$it } }""" }
        val recipe = read(
            """
            { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T09:05:00Z",
              "masks": [ { "target": "clouds", "adjustments": { "exposure": 1 } },
                         { "target": "sky", "adjustments": {} },
                         { "target": "people", "inverted": true, "adjustments": { "warmth": "warm", "tint": 0.3,
                           "vignette": 1, "exposure": 9 } },
                         7, $many ] }
            """.trimIndent(),
        )
        val masks = recipe.edits.masks
        assertEquals(MaskAdjustment.MAXIMUM, masks.size)
        // A value of the wrong type is unchanged, one out of range clamped, a key a mask does not have ignored.
        assertEquals(
            MaskAdjustment(MaskTarget.PEOPLE, inverted = true)
                .with(Adjustment.TINT, 0.3)
                .with(Adjustment.EXPOSURE, 2.0),
            masks.first(),
        )
        assertEquals(0.1, masks[1][Adjustment.EXPOSURE], 0.0)
    }

    /** Unchanged masks are written back exactly as read, also kinds this app does not know. */
    @Test
    fun unchangedMasksStayAsWritten() {
        val text = """
            { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T09:05:00Z",
              "masks": [ { "target": "clouds", "feather": 3, "adjustments": { "exposure": 1 } },
                         { "target": "sky", "adjustments": { "exposure": -0.4 } } ] }
        """.trimIndent()
        val recipe = read(text)
        val written = Json.parseToJsonElement(
            recipe.edited(recipe.edits.with(Adjustment.CONTRAST, 1.2), date).encode(),
        ).jsonObject
        assertEquals(Json.parseToJsonElement(text).jsonObject["masks"], written["masks"])
    }

    /** Changed masks are written as iOS writes them: target, `inverted` only when set, changed adjustments only. */
    @Test
    fun writesMasksAsIos() {
        val edits = PhotoEdits(
            masks = listOf(
                MaskAdjustment(MaskTarget.SKY).with(Adjustment.EXPOSURE, -0.45).with(Adjustment.CONTRAST, 1.0),
                MaskAdjustment(MaskTarget.PEOPLE, inverted = true).with(Adjustment.SHARPNESS, 0.5),
                MaskAdjustment(MaskTarget.SUBJECT),
            ),
        )
        val json = Json.parseToJsonElement(EditRecipe().edited(edits, date).encode()).jsonObject
        assertEquals(2, json["version"]!!.jsonPrimitive.content.toInt())
        val masks = json["masks"]!!.jsonArray
        assertEquals(2, masks.size)
        val sky = masks[0].jsonObject
        assertEquals(JsonPrimitive("sky"), sky["target"])
        assertNull(sky["inverted"])
        assertEquals(mapOf("exposure" to JsonPrimitive(-0.45)), sky["adjustments"]!!.jsonObject)
        val people = masks[1].jsonObject
        assertEquals(JsonPrimitive(true), people["inverted"])
        assertEquals(mapOf("sharpness" to JsonPrimitive(0.5)), people["adjustments"]!!.jsonObject)
        // Round trip.
        assertEquals(edits.normalized.masks, read(EditRecipe().edited(edits, date).encode()).edits.masks)
    }

    @Test
    fun removingTheLastMaskRemovesTheKey() {
        val recipe = read(portrait)
        val json = Json.parseToJsonElement(recipe.edited(recipe.edits.copy(masks = emptyList()), date).encode())
        assertNull(json.jsonObject["masks"])
        assertTrue(read(portrait).edited(PhotoEdits(), date).isIdentity)
    }

    @Test
    fun masksArePartOfTheLook() {
        val recipe = read(portrait)
        assertEquals(2, recipe.look.edits.masks.size)
        val target = EditRecipe(edits = PhotoEdits(rotation = 1)).withLook(recipe.look)
        assertEquals(1, target.edits.rotation)
        assertEquals(recipe.edits.masks, target.edits.masks)
        assertTrue(PhotoEdits(masks = recipe.edits.masks).withoutAdjustments().masks.isEmpty())
        assertFalse(PhotoEdits(masks = recipe.edits.masks).isIdentity)
        assertTrue(PhotoEdits(masks = listOf(MaskAdjustment(MaskTarget.SKY))).isIdentity)
    }

    @Test
    fun builtInMaskPresetsAreTheIosOnes() {
        val sky = BuiltInPreset.DRAMATIC_SKY.recipe.toJson()["masks"]!!.jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("sky"), sky["target"])
        assertEquals(
            mapOf("contrast" to 1.15, "exposure" to -0.45, "saturation" to 1.2),
            sky["adjustments"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content.toDouble() },
        )
        val portrait = BuiltInPreset.PORTRAIT.recipe.edits.masks
        assertEquals(listOf(MaskTarget.SUBJECT, MaskTarget.BACKGROUND), portrait.map { it.target })
        assertEquals(0.15, portrait[0][Adjustment.VIBRANCE], 0.0)
        assertEquals(0.85, portrait[1][Adjustment.SATURATION], 0.0)
    }

    @Test
    fun newMasksStartVisible() {
        assertEquals(0.2, MaskAdjustment.started(MaskTarget.SUBJECT)[Adjustment.EXPOSURE], 0.0)
        assertEquals(0.2, MaskAdjustment.started(MaskTarget.PEOPLE)[Adjustment.EXPOSURE], 0.0)
        assertEquals(-0.2, MaskAdjustment.started(MaskTarget.BACKGROUND)[Adjustment.EXPOSURE], 0.0)
        assertEquals(1.15, MaskAdjustment.started(MaskTarget.SKY)[Adjustment.SATURATION], 0.0)
        assertTrue(MaskAdjustment(MaskTarget.BACKGROUND).invertsSegmentation)
        assertFalse(MaskAdjustment(MaskTarget.BACKGROUND, inverted = true).invertsSegmentation)
        assertEquals(MaskTarget.SUBJECT, MaskTarget.BACKGROUND.segmentation)
    }

    /** A blue sky over a textured green field with a grey cloud in it: the sky and the cloud, not the field. */
    @Test
    fun findsTheSky() {
        val width = 40
        val height = 30
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            when {
                y >= height / 2 -> if ((x + y) % 2 == 0) rgb(40, 120, 30) else rgb(90, 170, 60)
                x in 10..13 && y in 4..6 -> if ((x + y) % 2 == 0) rgb(90, 90, 90) else rgb(200, 200, 200)
                else -> rgb(70, 140, 230 - y)
            }
        }
        val sky = SkyMask.find(pixels, width, height)
        assertNotNull(sky)
        checkNotNull(sky)
        assertEquals(1.0, sky.at(20, 2), 0.0)
        // The cloud lies inside the sky.
        assertEquals(1.0, sky.at(11, 5), 0.0)
        assertEquals(0.0, sky.at(20, height - 3), 0.0)
        // Softened at the horizon.
        val edge = sky.at(20, height / 2 - 1)
        assertTrue("$edge", edge > 0.0 && edge < 1.0)
    }

    @Test
    fun noSkyInADarkPicture() {
        val pixels = IntArray(20 * 20) { if (it % 2 == 0) rgb(20, 30, 10) else rgb(60, 40, 30) }
        assertNull(SkyMask.find(pixels, 20, 20))
    }

    @Test
    fun upsamplingFollowsThePicturesEdges() {
        // A small mask with a soft edge between columns 1 and 2, over a picture whose edge lies at x = 9 of 16.
        val small = MaskField(byteArrayOf(-1, -1, 0x80.toByte(), 0, -1, -1, 0x80.toByte(), 0), 4, 2)
        val picture = IntArray(16 * 8) { if (it % 16 < 9) rgb(250, 250, 250) else rgb(10, 10, 10) }
        val smallLumas = intArrayOf(250, 250, 130, 10, 250, 250, 130, 10)
        val up = MaskUpsampling.upsample(small, smallLumas, picture, 16, 8)
        assertEquals(16, up.width)
        // The bright side stays covered, the dark side is not, up to the picture's edge.
        assertTrue(up.at(8, 4) > 0.9)
        assertTrue(up.at(9, 4) < 0.1)
        // The same size is the mask itself.
        assertTrue(MaskUpsampling.upsample(small, smallLumas, IntArray(8), 4, 2) === small)
    }

    @Test
    fun maskFieldScalesBilinearly() {
        val field = MaskField(byteArrayOf(0, -1), 2, 1)
        assertEquals(0.0, field.sample(0, 0, 4, 1), 0.0)
        assertEquals(0.25, field.sample(1, 0, 4, 1), 0.01)
        assertEquals(1.0, field.sample(3, 0, 4, 1), 0.0)
        assertEquals(1.0, field.inverted().at(0, 0), 0.0)
    }

    /** Applying a mask: only where it covers, half where it covers half. */
    @Test
    fun blendFollowsTheMask() {
        val pixels = IntArray(3) { rgb(100, 100, 100) }
        val field = MaskField(byteArrayOf(0, 0x80.toByte(), -1), 3, 1)
        val mask = MaskAdjustment(MaskTarget.SKY).with(Adjustment.BRIGHTNESS, 0.2)
        val out = MaskBlend.apply(pixels, 3, 1, mask, field)
        assertEquals(pixels[0], out[0])
        val full = 100 + (0.2 * 255).toInt()
        assertEquals(full, out[2] and 0xFF, 1)
        assertEquals((100 + full) / 2, out[1] and 0xFF, 1)
        val inverted = MaskBlend.apply(pixels, 3, 1, mask, field, invert = true)
        assertEquals(pixels[2], inverted[2])
        assertEquals(full, inverted[0] and 0xFF, 1)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("$expected ≠ $actual", kotlin.math.abs(expected - actual) <= tolerance)

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
