/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases of iOS `BestShotMeasureTests` (sharpness, regions, exposure) and the perceptual hashes. */
class GreyPictureTest {
    @Test
    fun blurLowersSharpness() {
        val sharp = TestScenes.scene().fitted(BestShot.ANALYSIS_EDGE)
        val soft = TestScenes.blurred(TestScenes.scene(), radius = 3).fitted(BestShot.ANALYSIS_EDGE)
        assertEquals(768, sharp.width)
        assertEquals(576, sharp.height)
        val sharpness = sharp.sharpness(sharp.laplacian())
        val softness = soft.sharpness(soft.laplacian())
        assertTrue("$sharpness vs $softness", sharpness > softness + 1)
        // A flat picture has no detail at all.
        val flat = GreyPicture(64, 64, FloatArray(64 * 64) { 128f })
        assertEquals(0f, flat.sharpness(flat.laplacian()))
    }

    @Test
    fun regionsAreMeasuredWhereTheyAre() {
        // Detail only in the top half (rows 0…31 are the top); regions start at the top left on Android.
        val tones = FloatArray(64 * 64) { 100f }
        for (y in 0 until 32) for (x in 0 until 64) if ((x + y) % 2 == 0) tones[y * 64 + x] = 200f
        val picture = GreyPicture(64, 64, tones)
        val laplacian = picture.laplacian()
        val top = picture.sharpness(laplacian, PictureRegion(0f, 0f, 1f, 0.45f))
        val bottom = picture.sharpness(laplacian, PictureRegion(0f, 0.55f, 1f, 0.45f))
        assertTrue("$top", top > 10)
        assertEquals(0f, bottom)
    }

    @Test
    fun exposureCountsClippingAndTone() {
        val good = IntArray(256).also { for (v in 20..230) it[v] = 10 }
        assertEquals(1f, GreyPicture.exposure(good).score)
        val blown = good.copyOf().also { it[255] = 1500 }
        val overexposed = GreyPicture.exposure(blown)
        assertTrue(overexposed.highlights > 0.3f)
        assertTrue(overexposed.score < 0.3f)
        val dark = IntArray(256).also { for (v in 0..40) it[v] = 10 }
        assertTrue(GreyPicture.exposure(dark).score < 0.7f)
    }

    @Test
    fun greyFromColourAndResizing() {
        val red = 0xFFFF0000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val picture = GreyPicture.fromArgb(2, 1, intArrayOf(red, white))
        assertEquals(0.299f * 255, picture.tones[0], 0.01f)
        assertEquals(255f, picture.tones[1], 0.01f)
        // 4 × 4 → 2 × 2 averages each quarter.
        val quarters = GreyPicture(4, 4, FloatArray(16) { i -> if (i % 4 < 2) 0f else 100f }).resized(2, 2)
        assertEquals(listOf(0f, 100f, 0f, 100f), quarters.tones.toList())
    }

    /** Frames of one scene are alike; another scene is not; small shifts, blur and brightness keep a scene. */
    @Test
    fun perceptualHashesTellScenesApart() {
        val scene = PerceptualHash.of(TestScenes.scene(seed = 3))
        val shifted = PerceptualHash.of(TestScenes.shifted(TestScenes.scene(seed = 3), dx = 12, dy = 6))
        val blurred = PerceptualHash.of(TestScenes.blurred(TestScenes.scene(seed = 3), radius = 2))
        val brighter = PerceptualHash.of(TestScenes.brightened(TestScenes.scene(seed = 3), by = 25f))
        assertTrue(PerceptualHash.isAlike(scene, shifted))
        assertTrue(PerceptualHash.isAlike(scene, blurred))
        assertTrue(PerceptualHash.isAlike(scene, brighter))
        for (seed in 4..12) {
            val another = PerceptualHash.of(TestScenes.scene(seed = seed))
            assertFalse("seed $seed", PerceptualHash.isAlike(scene, another))
        }
        assertEquals(0, PerceptualHash.distance(scene.perceptual, scene.perceptual))
        assertEquals(64, PerceptualHash.distance(0L, -1L))
    }
}
