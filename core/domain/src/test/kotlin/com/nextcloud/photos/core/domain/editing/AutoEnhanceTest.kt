/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Auto-enhance (EDIT-FORMAT §3.2, §4.2): levels, midtones and vibrance worked out from the picture. */
class AutoEnhanceTest {
    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** A dull, dark, low-contrast picture: grey-greens between 40 and 150. */
    private fun dull(width: Int, height: Int) = IntArray(width * height) { index ->
        val x = index % width
        val y = index / width
        val v = 40 + (110 * (x + y) / (width + height - 2))
        argb(v, v + 10, v - 5)
    }

    /** A picture that uses the whole range with strong colours. */
    private fun vivid(width: Int, height: Int) = IntArray(width * height) { index ->
        val v = 255 * (index % width) / (width - 1)
        when (index / width % 3) {
            0 -> argb(v, 0, 0)
            1 -> argb(0, v, 255 - v)
            else -> argb(v, v, v)
        }
    }

    @Test
    fun aDullPictureIsStretchedAndLivened() {
        val pixels = dull(120, 80)
        val enhance = AutoEnhance.analyze(pixels, 120, 80)
        assertTrue(enhance.toString(), enhance.black > 0.1 - 0.03 && enhance.black <= AutoEnhance.MAX_BLACK)
        assertEquals(AutoEnhance.MIN_WHITE, enhance.white, 0.0)
        assertTrue(enhance.vibrance > 0)
        assertTrue(enhance.vibrance <= AutoEnhance.MAX_VIBRANCE)
        val result = enhance.apply(pixels)
        // Darker darks, lighter lights: more contrast; alpha kept.
        assertTrue(result.first() and 0xFF < pixels.first() and 0xFF)
        assertTrue((result.last() shr 8) and 0xFF > (pixels.last() shr 8) and 0xFF)
        assertEquals(0xFF, result[0] ushr 24)
    }

    @Test
    fun aGoodPictureIsLeftAsItIs() {
        val pixels = vivid(256, 3)
        val enhance = AutoEnhance.analyze(pixels, 256, 3)
        assertEquals(0.0, enhance.black, 0.0)
        assertEquals(1.0, enhance.white, 0.0)
        assertEquals(0.0, enhance.vibrance, 0.0)
        assertTrue(enhance.gamma in AutoEnhance.MIN_GAMMA..AutoEnhance.MAX_GAMMA)
    }

    /** A flat picture (fog, a wall) is not stretched into noise. */
    @Test
    fun aFlatPictureIsNotStretched() {
        val pixels = IntArray(100) { argb(120 + it % 5, 120, 120) }
        val enhance = AutoEnhance.analyze(pixels, 10, 10)
        assertEquals(0.0, enhance.black, 0.0)
        assertEquals(1.0, enhance.white, 0.0)
    }

    /** A tile and the large picture get the same values: grid, viewer and saved file look alike. */
    @Test
    fun theSizeDoesNotMatter() {
        val large = AutoEnhance.analyze(dull(1200, 800), 1200, 800)
        val small = AutoEnhance.analyze(dull(120, 80), 120, 80)
        assertEquals(large.black, small.black, 0.02)
        assertEquals(large.white, small.white, 0.02)
        assertEquals(large.gamma, small.gamma, 0.03)
        assertEquals(large.vibrance, small.vibrance, 0.02)
    }

    @Test
    fun identityChangesNothing() {
        val pixels = dull(4, 4)
        assertTrue(AutoEnhance().isIdentity)
        assertTrue(AutoEnhance().apply(pixels) === pixels)
        assertEquals(0.0, AutoEnhance().tone(0.0), 0.0)
        assertEquals(1.0, AutoEnhance(black = 0.1, white = 0.9).tone(0.95), 0.0)
    }

    /** `adjustments.autoEnhance` is read, written (version 1), part of the look and pasted with it. */
    @Test
    fun inTheRecipe() {
        val text = """{"format":"nextcloud-photos-edit","version":1,"updatedAt":"2026-01-01T00:00:00Z",
            "adjustments":{"autoEnhance":true,"exposure":0.2},"geometry":{"rotation":1}}"""
        val recipe = EditRecipe.decodeOrNull(text)!!
        assertTrue(recipe.edits.autoEnhance)
        assertFalse(recipe.edits.isIdentity)
        assertEquals(1, recipe.requiredVersion)
        assertTrue(recipe.look.edits.autoEnhance)
        val off = recipe.edited(recipe.edits.copy(autoEnhance = false), recipe.updatedAt)
        assertFalse("autoEnhance" in off.toJson()["adjustments"]!!.jsonObject)
        val on = EditRecipe().edited(PhotoEdits(autoEnhance = true), recipe.updatedAt)
        assertEquals(JsonPrimitive(true), on.toJson()["adjustments"]!!.jsonObject["autoEnhance"])
        assertFalse(on.isIdentity)
        val pasted = PhotoEdits(rotation = 2).withLookOf(recipe.edits)
        assertTrue(pasted.autoEnhance)
        assertEquals(2, pasted.rotation)
        assertFalse(recipe.edits.withoutAdjustments().autoEnhance)
    }
}
