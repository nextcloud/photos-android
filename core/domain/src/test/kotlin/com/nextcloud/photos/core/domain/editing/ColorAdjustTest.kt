/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reference arithmetic of the adjustments (EDIT-FORMAT.md §4.2), against values worked out by hand from the
 * formulas. The renderers of core/editing are compared with this reference (golden tests there).
 */
class ColorAdjustTest {
    private fun adjust(vararg values: Pair<Adjustment, Double>) =
        ColorAdjust.of(values.fold(PhotoEdits()) { edits, (key, value) -> edits.with(key, value) })

    private fun assertRgb(expected: Triple<Double, Double, Double>, actual: Triple<Double, Double, Double>) {
        assertEquals("red", expected.first, actual.first, TOLERANCE)
        assertEquals("green", expected.second, actual.second, TOLERANCE)
        assertEquals("blue", expected.third, actual.third, TOLERANCE)
    }

    @Test
    fun identityChangesNothing() {
        val identity = ColorAdjust.of(PhotoEdits())
        assertTrue(identity.isIdentity)
        for (value in listOf(0.0, 0.1, 0.5, 0.73, 1.0)) {
            assertRgb(Triple(value, 1 - value, value / 2), identity.apply(value, 1 - value, value / 2))
        }
    }

    /** One stop more doubles the linear light: sRGB 0.5 (linear 0.2140) → linear 0.4281 → sRGB 0.6859. */
    @Test
    fun exposureDoublesLinearLight() {
        val (r, _, _) = adjust(Adjustment.EXPOSURE to 1.0).apply(0.5, 0.5, 0.5)
        assertEquals(0.68585, r, TOLERANCE)
        assertEquals(0.5, ColorAdjust.linearToSrgb(ColorAdjust.srgbToLinear(0.5)), 1e-12)
        assertEquals(0.21404, ColorAdjust.srgbToLinear(0.5), TOLERANCE)
    }

    @Test
    fun colorControls() {
        // Saturation 0: the Rec. 709 luma of pure red.
        assertRgb(Triple(0.2125, 0.2125, 0.2125), adjust(Adjustment.SATURATION to 0.0).apply(1.0, 0.0, 0.0))
        // Contrast around mid grey.
        assertEquals(0.125, adjust(Adjustment.CONTRAST to 1.5).apply(0.25, 0.25, 0.25).first, TOLERANCE)
        assertEquals(0.5, adjust(Adjustment.CONTRAST to 1.5).apply(0.5, 0.5, 0.5).first, TOLERANCE)
        // Brightness is added.
        assertEquals(0.4, adjust(Adjustment.BRIGHTNESS to 0.1).apply(0.3, 0.3, 0.3).first, TOLERANCE)
    }

    @Test
    fun shadowsAndHighlights() {
        // Shadows +1 lift a luma of ⅓ by 0.9 · ⅓ · (⅔)² = 0.1333.
        assertEquals(0.46667, adjust(Adjustment.SHADOWS to 1.0).apply(1.0 / 3, 1.0 / 3, 1.0 / 3).first, TOLERANCE)
        // Highlights 0 pull a luma of ⅔ down by 1.2 · (⅔)² · ⅓ = 0.1778.
        assertEquals(0.48889, adjust(Adjustment.HIGHLIGHTS to 0.0).apply(2.0 / 3, 2.0 / 3, 2.0 / 3).first, TOLERANCE)
        // Black and white stay.
        val both = adjust(Adjustment.SHADOWS to 1.0, Adjustment.HIGHLIGHTS to 0.0)
        assertEquals(0.0, both.apply(0.0, 0.0, 0.0).first, TOLERANCE)
        assertEquals(1.0, both.apply(1.0, 1.0, 1.0).first, TOLERANCE)
        // The tone curve never turns back, at the ends of both sliders.
        for (shadows in listOf(-1.0, 1.0)) {
            for (highlights in listOf(0.0, 1.0)) {
                val tone = adjust(Adjustment.SHADOWS to shadows, Adjustment.HIGHLIGHTS to highlights)
                var last = -1.0
                for (step in 0..100) {
                    val value = tone.toneLuma(step / 100.0)
                    assertTrue("$shadows $highlights $step", value >= last)
                    last = value
                }
            }
        }
        // Colours keep their hue: the channels are scaled together.
        val (r, g, b) = adjust(Adjustment.SHADOWS to 1.0).apply(0.4, 0.2, 0.1)
        assertEquals(2.0, r / g, TOLERANCE)
        assertEquals(2.0, g / b, TOLERANCE)
    }

    /** Vibrance spares colours that are saturated already. */
    @Test
    fun vibrance() {
        val vibrance = adjust(Adjustment.VIBRANCE to 1.0)
        assertRgb(Triple(1.0, 0.0, 0.0), vibrance.apply(1.0, 0.0, 0.0))
        assertRgb(Triple(0.5, 0.5, 0.5), vibrance.apply(0.5, 0.5, 0.5))
        val (r, g, _) = vibrance.apply(0.6, 0.5, 0.5)
        assertTrue(r - g > 0.1 * 1.8)
    }

    /** Warmth makes grey orange and keeps its luminance; tint towards magenta lowers green. */
    @Test
    fun whiteBalance() {
        val (wr, wg, wb) = adjust(Adjustment.WARMTH to 1.0).apply(0.5, 0.5, 0.5)
        assertTrue("$wr $wg $wb", wr > wg && wg > wb)
        val gains = ColorAdjust.whiteBalance(1.0, 0.0)
        assertEquals(1.0, 0.2126 * gains.first + 0.7152 * gains.second + 0.0722 * gains.third, 1e-12)
        val (cr, _, cb) = adjust(Adjustment.WARMTH to -1.0).apply(0.5, 0.5, 0.5)
        assertTrue(cb > cr)
        val (mr, mg, mb) = adjust(Adjustment.TINT to 1.0).apply(0.5, 0.5, 0.5)
        assertTrue(mg < mr && mg < mb)
        val (gr, gg, gb) = adjust(Adjustment.TINT to -1.0).apply(0.5, 0.5, 0.5)
        assertTrue(gg > gr && gg > gb)
        assertEquals(Triple(1.0, 1.0, 1.0), ColorAdjust.whiteBalance(0.0, 0.0))
    }

    @Test
    fun resultsStayInRange() {
        val strong = adjust(
            Adjustment.EXPOSURE to 2.0,
            Adjustment.CONTRAST to 1.5,
            Adjustment.SATURATION to 2.0,
            Adjustment.WARMTH to 1.0,
        )
        val (r, g, b) = strong.apply(0.9, 0.1, 0.5)
        for (value in listOf(r, g, b)) assertTrue(value in 0.0..1.0)
    }

    private companion object {
        const val TOLERANCE = 1e-4
    }
}
