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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Curves, the colour mixer, filters, version-2 recipes, looks and presets (docs/EDIT-FORMAT.md §3–§5), with the cases
 * of photos-apple `EditDepthTests`.
 */
class EditLookTest {
    private val date = Instant.parse("2026-11-26T10:00:00Z")

    /** iOS `EditDepthTests.deep`: a recipe that uses every part of version 2 this app knows, and masks. */
    private val deep: EditRecipe = EditRecipe.decodeOrNull(
        """
        { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T10:00:00Z",
          "geometry": { "rotation": 1, "crop": { "x": 0.1, "y": 0.1, "width": 0.8, "height": 0.8 } },
          "adjustments": { "exposure": 0.3, "noiseReduction": 0.4, "colorNoiseReduction": 0.2, "sharpness": 0.5,
                           "vignette": 0.6, "autoEnhance": true },
          "curves": { "rgb": [[0, 0], [0.25, 0.2], [0.75, 0.82], [1, 1]], "blue": [[0, 0.05], [1, 1]] },
          "colorMixer": { "blue": { "saturation": 0.3, "luminance": -0.2 }, "orange": { "hue": -0.1 } },
          "masks": [ { "target": "sky", "adjustments": { "exposure": -0.4 } },
                     { "target": "people", "inverted": true, "adjustments": { "warmth": 0.2 } } ],
          "filter": "noir",
          "raw": { "exposure": 0.2, "colorNoiseReduction": 0.4, "detail": 0.6 },
          "live": { "effect": "bounce" } }
        """.trimIndent(),
    )!!

    // Curves

    @Test
    fun aCurveIsSortedClampedAndMerged() {
        val curve = ToneCurve.of(
            listOf(
                CurvePoint(1.2, 1.0),
                CurvePoint(0.5, 0.6),
                CurvePoint(0.0, -0.1),
                CurvePoint(0.505, 0.7),
                CurvePoint(Double.NaN, 0.3),
            ),
        )
        assertEquals(listOf(0.0, 0.505, 1.0), curve.points.map { it.x })
        assertEquals(0.0, curve.points.first().y, 0.0)
        assertEquals(0.7, curve.points[1].y, 0.0)
        assertEquals(ToneCurve.IDENTITY, ToneCurve.of(listOf(CurvePoint(0.3, 0.3))))
        assertTrue(ToneCurve.IDENTITY.isIdentity)
        assertFalse(curve.isIdentity)
        val many = ToneCurve.of((0..30).map { CurvePoint(it / 30.0, it / 30.0) })
        assertEquals(ToneCurve.MAXIMUM_POINTS, many.points.size)
        assertEquals(1.0, many.points.last().x, 0.0)
    }

    @Test
    fun theSplineGoesThroughItsPointsAndNeverOvershoots() {
        val curve = ToneCurve.of(0.0 to 0.0, 0.2 to 0.05, 0.25 to 0.9, 1.0 to 1.0)
        curve.points.forEach { assertEquals(it.y, curve.value(it.x), 1e-9) }
        val table = curve.table(512)
        for (index in 1 until table.size) assertTrue(table[index] >= table[index - 1] - 1e-9)
        assertTrue(table.all { it in 0.0..1.0 })
    }

    /** EDIT-FORMAT §4.4 by hand: three points, tangents 0.5·(d0+d1) inside, the Hermite basis at t = 0.5. */
    @Test
    fun theSplineIsTheDocumentedHermiteCurve() {
        val curve = ToneCurve.of(0.0 to 0.0, 0.5 to 0.75, 1.0 to 1.0)
        // Slopes 1.5 and 0.5; tangents 1.5, 1.0, 0.5 (no limiting: (1/1.5)² + … < 9).
        // At x = 0.25: t = 0.5, h = 0.5: 0.5·0 + 0.125·0.5·1.5 + 0.5·0.75 + (−0.125)·0.5·1.0.
        assertEquals(0.125 * 0.5 * 1.5 + 0.5 * 0.75 - 0.125 * 0.5, curve.value(0.25), 1e-12)
    }

    @Test
    fun endPointsSetBlackAndWhitePoints() {
        val curve = ToneCurve.of(0.1 to 0.0, 0.9 to 1.0)
        assertEquals(0.0, curve.value(0.05), 0.0)
        assertEquals(1.0, curve.value(0.95), 0.0)
        assertEquals(0.5, curve.value(0.5), 1e-9)
        assertEquals(curve, curve.removing(0))
    }

    @Test
    fun channelCurvesFollowTheRgbCurve() {
        val curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.2, 1.0 to 1.0), red = ToneCurve.of(0.0 to 0.0, 1.0 to 0.5))
        val table = curves.table()
        assertEquals(0.1, table[0].toDouble(), 0.001)
        assertEquals(0.2, table[1].toDouble(), 0.001)
        assertEquals(0.2, table[2].toDouble(), 0.001)
    }

    @Test
    fun movingKeepsAPointBetweenItsNeighbours() {
        val curve = ToneCurve.of(0.0 to 0.0, 0.5 to 0.5, 1.0 to 1.0)
        val moved = curve.moving(1, CurvePoint(0.995, 0.2))
        assertEquals(3, moved.points.size)
        assertEquals(1.0 - ToneCurve.MINIMUM_GAP, moved.points[1].x, 1e-12)
        assertEquals(0.2, moved.points[1].y, 0.0)
    }

    // Colour mixer

    @Test
    fun rangeWeightsAddUpToOne() {
        var hue = 0.0
        while (hue < 360) {
            assertEquals(1.0, ColorMixer.weights(hue).sumOf { it.second }, 1e-9)
            hue += 7.5
        }
        assertEquals(1.0, ColorMixer.weights(225.0).first { it.first == ColorBand.BLUE }.second, 0.0)
        val between = ColorMixer.weights(292.5)
        assertTrue(between.any { it.first == ColorBand.PURPLE && kotlin.math.abs(it.second - 0.5) < 1e-9 })
        assertTrue(between.any { it.first == ColorBand.MAGENTA && kotlin.math.abs(it.second - 0.5) < 1e-9 })
        assertTrue(ColorMixer.weights(350.0).any { it.first == ColorBand.RED && it.second > 0.7 })
    }

    @Test
    fun theMixerChangesOnlyItsColours() {
        val mixer = ColorMixer().with(ColorBand.BLUE, BandAdjustment(saturation = -1.0))
        val blue = mixer.map(0.1, 0.2, 0.9)
        val before = ColorMixer.hsl(0.1, 0.2, 0.9).second
        val after = ColorMixer.hsl(blue.first, blue.second, blue.third).second
        assertTrue(after < before * 0.5)
        val red = mixer.map(0.9, 0.1, 0.1)
        assertEquals(0.9, red.first, 1e-9)
        assertEquals(0.1, red.second, 1e-9)
        assertEquals(Triple(0.4, 0.4, 0.4), mixer.map(0.4, 0.4, 0.4))
    }

    @Test
    fun hueAndLuminanceMoveTheColour() {
        val mixer = ColorMixer().with(ColorBand.GREEN, BandAdjustment(hue = 1.0, luminance = -1.0))
        val (r, g, b) = mixer.map(0.2, 0.8, 0.2)
        val (hue, _, lightness) = ColorMixer.hsl(r, g, b)
        assertEquals(150.0, hue, 0.5)
        assertTrue(lightness < ColorMixer.hsl(0.2, 0.8, 0.2).third)
        assertTrue(ColorMixer(mapOf(ColorBand.RED to BandAdjustment())).isIdentity)
    }

    // Filters

    @Test
    fun filtersAreReadByTheirIosNames() {
        assertEquals(
            listOf("none", "vivid", "vividWarm", "vividCool", "dramatic", "mono", "silvertone", "noir"),
            PhotoFilter.entries.map { it.key },
        )
        assertEquals(PhotoFilter.NONE, PhotoFilter.of("sepia"))
        assertEquals("CIPhotoEffectNoir", PhotoFilter.NOIR.coreImage)
    }

    @Test
    fun blackAndWhiteFiltersLeaveNoColour() {
        for (filter in listOf(PhotoFilter.MONO, PhotoFilter.SILVERTONE, PhotoFilter.NOIR)) {
            val (r, g, b) = ColorLook(filter = filter).apply(0.9, 0.3, 0.1)
            assertEquals(filter.key, r, g, 1e-9)
            assertEquals(filter.key, g, b, 1e-9)
        }
        // Mono is the Rec. 709 luma.
        val (grey) = ColorLook(filter = PhotoFilter.MONO).apply(0.9, 0.3, 0.1)
        assertEquals(0.2125 * 0.9 + 0.7154 * 0.3 + 0.0721 * 0.1, grey, 1e-9)
        // Noir has more contrast than Silvertone.
        val dark = 0.2
        val noir = ColorLook(filter = PhotoFilter.NOIR).apply(dark, dark, dark).first
        val tonal = ColorLook(filter = PhotoFilter.SILVERTONE).apply(dark, dark, dark).first
        assertTrue(noir < tonal)
    }

    @Test
    fun warmAndCoolFiltersShiftTheWhiteBalance() {
        val (wr, _, wb) = ColorLook(filter = PhotoFilter.VIVID_WARM).apply(0.6, 0.6, 0.6)
        assertTrue(wr > wb)
        val (cr, _, cb) = ColorLook(filter = PhotoFilter.VIVID_COOL).apply(0.6, 0.6, 0.6)
        assertTrue(cb > cr)
    }

    // Recipes of version 2

    /** iOS `version2IsReadAsDocumented` (without masks, which this app keeps as they are). */
    @Test
    fun version2IsReadAsDocumented() {
        val recipe = EditRecipe.decodeOrNull(
            """
            { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-11-26T10:00:00Z",
              "adjustments": { "noiseReduction": 3, "colorNoiseReduction": 0.5 },
              "curves": { "rgb": [[0, 0], [0.25, 0.2], [0.75, 0.82], [1, 1]], "blue": [[0, 0.05], [1, 1]],
                          "alpha": [[0, 1]], "red": [[0.5]] },
              "colorMixer": { "blue": { "saturation": 0.3, "luminance": -7 }, "teal": { "hue": 1 } } }
            """.trimIndent(),
        )!!
        val edits = recipe.edits
        assertEquals(1.0, edits[Adjustment.NOISE_REDUCTION], 0.0)
        assertEquals(0.5, edits[Adjustment.COLOR_NOISE_REDUCTION], 0.0)
        assertEquals(4, edits.curves.rgb.points.size)
        assertEquals(CurvePoint(0.0, 0.05), edits.curves.blue.points.first())
        assertTrue(edits.curves.red.isIdentity)
        assertEquals(BandAdjustment(saturation = 0.3, luminance = -1.0), edits.colorMixer[ColorBand.BLUE])
        assertEquals(1, edits.colorMixer.bands.size)
    }

    @Test
    fun version2RoundTrips() {
        val again = EditRecipe.decodeOrNull(deep.encode())!!
        assertEquals(deep.edits, again.edits)
        assertEquals(2, again.requiredVersion)
        assertEquals(deep.renderingDigest, again.renderingDigest)
        val json = Json.parseToJsonElement(deep.encode()).jsonObject
        assertEquals(JsonPrimitive("noir"), json["filter"])
        assertEquals(2, json["curves"]!!.jsonObject.size)
        assertEquals(2, json["masks"]!!.jsonArray.size)
    }

    @Test
    fun theLowestVersionIsWritten() {
        val curves = EditRecipe(PhotoEdits(curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.1, 1.0 to 1.0))))
        assertEquals(2, curves.requiredVersion)
        val mixer = EditRecipe(PhotoEdits(colorMixer = ColorMixer().with(ColorBand.RED, BandAdjustment(hue = 0.2))))
        assertEquals(2, mixer.requiredVersion)
        // Filters, sharpness and vignette are of version 1.
        val filter = EditRecipe(PhotoEdits(filter = PhotoFilter.MONO).with(Adjustment.VIGNETTE, 1.0))
        assertEquals(1, filter.requiredVersion)
        // Taking a curve back to a straight line removes it.
        val straight = curves.edited(curves.edits.copy(curves = ToneCurves()), date)
        assertNull(Json.parseToJsonElement(straight.encode()).jsonObject["curves"])
        assertEquals(1, straight.requiredVersion)
    }

    // Looks and presets

    @Test
    fun aLookLeavesTheGeometryBehind() {
        val look = deep.look
        assertEquals(0, look.edits.rotation)
        assertNull(look.edits.crop)
        val json = look.toJson()
        assertEquals(2, json["masks"]!!.jsonArray.size)
        assertTrue("raw" in json)
        assertFalse("live" in json)
        assertTrue(deep.hasLook)
        assertFalse(EditRecipe(PhotoEdits().rotated(clockwise = false)).hasLook)
    }

    @Test
    fun aPresetKeepsTheTargetsCropAndTurns() {
        val target = EditRecipe(
            PhotoEdits(crop = CropRect(0.1, 0.1, 0.5, 0.5)).rotated(clockwise = true).with(Adjustment.EXPOSURE, 1.0),
        )
        val pasted = target.withLook(deep)
        assertEquals(target.edits.crop, pasted.edits.crop)
        assertEquals(target.edits.rotation, pasted.edits.rotation)
        assertEquals(0.3, pasted.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(deep.edits.curves, pasted.edits.curves)
        val json = pasted.toJson()
        // Masks and auto-enhance come with the look; RAW settings do not (this app develops no RAW).
        assertEquals(2, json["masks"]!!.jsonArray.size)
        assertEquals(JsonPrimitive(true), json["adjustments"]!!.jsonObject["autoEnhance"])
        assertNull(json["raw"])
    }

    @Test
    fun builtInPresetsHaveTheIosIdsAndChangeSomething() {
        assertEquals(
            listOf(
                "builtin.vivid",
                "builtin.warm",
                "builtin.cool",
                "builtin.matte",
                "builtin.blackAndWhite",
                "builtin.dramaticSky",
                "builtin.portrait",
                "builtin.night",
            ),
            BuiltInPreset.entries.map { it.id },
        )
        for (preset in BuiltInPreset.entries) {
            assertTrue(preset.key, preset.recipe.hasLook)
            assertTrue(preset.preset.isBuiltIn)
            assertEquals(preset, preset.preset.builtIn)
        }
        assertEquals(
            mapOf(
                BuiltInPreset.DRAMATIC_SKY to setOf(MaskTarget.SKY),
                BuiltInPreset.PORTRAIT to setOf(MaskTarget.SUBJECT),
            ),
            BuiltInPreset.entries.filter { it.segmentations.isNotEmpty() }.associateWith { it.segmentations },
        )
        val vivid = BuiltInPreset.VIVID.recipe.edits
        assertEquals(0.35, vivid[Adjustment.VIBRANCE], 0.0)
        assertEquals(1.06, vivid[Adjustment.CONTRAST], 0.0)
        assertEquals(4, vivid.curves.rgb.points.size)
    }

    @Test
    fun presetsMergePresetByPreset() {
        val old = Instant.ofEpochSecond(100)
        val new = Instant.ofEpochSecond(200)
        val local = listOf(EditPreset("a", "A here", deep.look, new), EditPreset("b", "B", deep.look, old))
        val remote = listOf(
            EditPreset("a", "A there", deep.look, old),
            EditPreset("b", "", EditRecipe(), new, deleted = true),
            EditPreset("c", "C", deep.look, old),
        )
        val merged = EditPreset.merge(local, remote)
        assertEquals("A here", merged.first { it.id == "a" }.name)
        assertTrue(merged.first { it.id == "b" }.deleted)
        assertEquals("C", merged.first { it.id == "c" }.name)
    }

    @Test
    fun thePresetFileRoundTrips() {
        val presets = listOf(
            EditPreset("a", "Evening", deep.look, Instant.parse("2026-11-26T10:00:00.123Z")),
            EditPreset("b", "", EditRecipe(), date, deleted = true),
        )
        val text = EditPresetFile.encode(presets)
        assertTrue(text.contains("nextcloud-photos-edit-presets"))
        assertTrue(text.contains("2026-11-26T10:00:00.123Z"))
        val decoded = EditPresetFile.decode(text)!!
        assertEquals(2, decoded.size)
        assertEquals(deep.look.edits, decoded[0].recipe.edits)
        assertEquals(Instant.parse("2026-11-26T10:00:00.123Z"), decoded[0].updatedAt)
        assertTrue(decoded[1].deleted)
    }

    /** The example of EDIT-FORMAT.md §5, as the iOS app writes it. */
    @Test
    fun readsTheIosPresetFile() {
        val presets = EditPresetFile.decode(
            """
            { "format": "nextcloud-photos-edit-presets", "version": 1,
              "presets": [
                { "id": "6F1C", "name": "Evening", "updatedAt": "2026-11-26T10:00:00.123Z",
                  "recipe": { "format": "nextcloud-photos-edit", "version": 2, "adjustments": { "warmth": 0.3 },
                              "masks": [ { "target": "sky", "adjustments": { "exposure": -0.4 } } ] } },
                { "id": "2B9A", "updatedAt": "2026-11-26T11:00:00.456Z", "deleted": true } ] }
            """.trimIndent(),
        )!!
        assertEquals(2, presets.size)
        assertEquals("Evening", presets[0].name)
        assertEquals(0.3, presets[0].recipe.edits[Adjustment.WARMTH], 0.0)
        assertTrue(presets[1].deleted)
        assertNull(
            EditPresetFile.decode("""{ "format": "nextcloud-photos-edit-presets", "version": 2, "presets": [] }"""),
        )
        assertNull(EditPresetFile.decode("""{ "format": "other", "version": 1, "presets": [] }"""))
    }
}
