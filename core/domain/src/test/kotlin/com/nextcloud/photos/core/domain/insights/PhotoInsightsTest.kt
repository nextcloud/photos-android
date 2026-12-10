/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.insights

import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Insights' scales, filters and summary (as iOS `PhotoInsightsTests`). */
class PhotoInsightsTest {
    /** The photo of iOS's test: a Nikon D700 at 35 mm, ƒ/2, ISO 125, 1/1000 s, at 5 in the morning. */
    private val nikon = ExifFacts(
        camera = "Nikon D700",
        focalLength = 35.0,
        aperture = 2.0,
        iso = 125,
        exposure = 1.0 / 1000,
        hour = 5,
    )

    @Test
    fun scalesPickTheNearestStop() {
        assertEquals(1.0 / 250, StopScale.SHUTTER.stop(1.0 / 320), DELTA)
        assertEquals(1.0 / 1000, StopScale.SHUTTER.stop(1.0 / 1250), DELTA)
        assertEquals(30.0, StopScale.SHUTTER.stop(45.0), DELTA)
        assertEquals(1.8, StopScale.APERTURE.stop(1.7), DELTA)
        assertEquals(1.8, StopScale.APERTURE.stop(9.0 / 5), DELTA)
        assertEquals(100.0, StopScale.ISO.stop(125.0), DELTA)
        assertEquals(400.0, StopScale.ISO.stop(300.0), DELTA)
        assertEquals(4.0, StopScale.FOCAL_LENGTH.stop(4.15), DELTA)
        assertEquals(35.0, StopScale.FOCAL_LENGTH.stop(33.0), DELTA)
        assertEquals(1200.0, StopScale.FOCAL_LENGTH.stop(2000.0), DELTA)
    }

    @Test
    fun rangesTileTheScaleAndHoldTheirValues() {
        for (scale in listOf(StopScale.FOCAL_LENGTH, StopScale.APERTURE, StopScale.ISO, StopScale.SHUTTER)) {
            scale.stops.forEachIndexed { index, stop ->
                val range = scale.range(stop)
                assertTrue(range.lower <= stop && stop < range.upper)
                if (index > 0) assertEquals(scale.range(scale.stops[index - 1]).upper, range.lower, DELTA)
            }
            assertEquals(0.0, scale.range(scale.stops.first()).lower, DELTA)
            assertEquals(Double.POSITIVE_INFINITY, scale.range(scale.stops.last()).upper, DELTA)
            // Every value lands in the range of its own stop.
            var value = scale.stops.first() / 3
            while (value < scale.stops.last() * 3) {
                assertTrue("$value", value in scale.range(scale.stop(value)))
                value *= STEP
            }
        }
    }

    @Test
    fun filtersMatchTheBarsTheyCameFrom() {
        assertTrue(InsightsFilter.Camera("Nikon D700").matches(nikon))
        assertFalse(InsightsFilter.Camera("Nikon D750").matches(nikon))
        assertTrue(InsightsFilter.FocalLength(35.0).matches(nikon))
        assertFalse(InsightsFilter.FocalLength(28.0).matches(nikon))
        assertTrue(InsightsFilter.Aperture(2.0).matches(nikon))
        assertTrue(InsightsFilter.Iso(100.0).matches(nikon))
        assertTrue(InsightsFilter.Shutter(1.0 / 1000).matches(nikon))
        assertTrue(InsightsFilter.Hour(5).matches(nikon))
        assertFalse(InsightsFilter.Lens("50mm").matches(nikon))
        assertFalse(InsightsFilter.FocalLength(35.0).matches(ExifFacts()))
        val keepers = InsightsFilter.Keepers(lens = null, camera = "Nikon D700")
        assertTrue(keepers.matches(nikon, CullingMark(flag = CullingFlag.PICK)))
        assertFalse(keepers.matches(nikon, CullingMark(2)))
        assertFalse(InsightsFilter.Keepers("50mm", null).matches(nikon, CullingMark(flag = CullingFlag.PICK)))
    }

    @Test
    fun keepers() {
        assertTrue(PhotoInsights.isKeeper(CullingMark(flag = CullingFlag.PICK)))
        assertTrue(PhotoInsights.isKeeper(CullingMark(3)))
        assertTrue(PhotoInsights.isKeeper(CullingMark(1, CullingFlag.PICK)))
        assertFalse(PhotoInsights.isKeeper(CullingMark(5, CullingFlag.REJECT)))
        assertFalse(PhotoInsights.isKeeper(CullingMark(2)))
        assertFalse(PhotoInsights.isKeeper(CullingMark.NONE))
    }

    @Test
    fun summarizes() {
        // Six with a 50 mm lens, two of them keepers; five with the camera's own lens, none kept; four without data.
        val canon = ExifFacts(
            camera = "Canon EOS 6D",
            lens = "EF50mm f/1.8 STM",
            focalLength = 50.0,
            aperture = 1.8,
            iso = 100,
            exposure = 1.0 / 250,
            hour = 9,
        )
        val rows =
            List(6) { InsightsRow(canon, CullingMark(flag = if (it < 2) CullingFlag.PICK else CullingFlag.REJECT)) } +
                List(5) {
                    InsightsRow(
                        ExifFacts(camera = "iPhone X", focalLength = 4.0, focalLength35 = 28.0, iso = 25, hour = 18),
                    )
                } +
                List(4) { InsightsRow(ExifFacts(hour = 12)) }
        val summary = PhotoInsights.summarize(rows.asSequence())
        assertEquals(15, summary.analysed)
        assertEquals(11, summary.withCameraData)
        assertEquals(6, summary.reviewed)
        assertEquals(2, summary.keepers)
        assertEquals(listOf("Canon EOS 6D", "iPhone X"), summary.cameras.map { it.key })
        assertEquals(listOf(6, 5), summary.cameras.map { it.count })
        assertEquals(listOf("EF50mm f/1.8 STM"), summary.lenses.map { it.key })
        assertEquals(listOf(InsightsBar(28.0, 5), InsightsBar(50.0, 6)), summary.focalLengths)
        assertEquals(listOf(InsightsBar(1.8, 6)), summary.apertures)
        assertEquals(listOf(InsightsBar(25.0, 5), InsightsBar(100.0, 6)), summary.isos)
        assertEquals(listOf(InsightsBar(1.0 / 250, 6)), summary.shutterSpeeds)
        assertEquals(6, summary.hours[9])
        assertEquals(5, summary.hours[18])
        assertEquals(4, summary.hours[12])
        assertEquals(15, summary.hours.sum())
        assertEquals(2, summary.keeperRates.size)
        assertEquals("EF50mm f/1.8 STM", summary.keeperRates[0].lens)
        assertEquals(2, summary.keeperRates[0].keepers)
        assertEquals(6, summary.keeperRates[0].total)
        assertNull(summary.keeperRates[1].lens)
        assertEquals("iPhone X", summary.keeperRates[1].camera)
        assertEquals(0.0, summary.keeperRates[1].rate, DELTA)
        assertEquals(InsightsFilter.Keepers(null, "iPhone X"), summary.keeperRates[1].filter)
    }

    @Test
    fun noKeeperRatesBeforeAnythingWasReviewedOrForFewPhotos() {
        val unreviewed = List(10) { InsightsRow(ExifFacts(camera = "Nikon Z 6", lens = "NIKKOR Z 24-70mm f/4 S")) }
        assertTrue(PhotoInsights.summarize(unreviewed.asSequence()).keeperRates.isEmpty())
        val few = List(4) { InsightsRow(ExifFacts(lens = "Rare lens"), CullingMark(flag = CullingFlag.PICK)) }
        assertEquals(
            listOf("NIKKOR Z 24-70mm f/4 S"),
            PhotoInsights.summarize((unreviewed + few).asSequence()).keeperRates.map { it.lens },
        )
        assertTrue(PhotoInsights.summarize(emptySequence()).isEmpty)
    }

    @Test
    fun filtersSurviveTheirNavigationKey() {
        val filters = listOf(
            InsightsFilter.Camera(
                "Nikon D700",
            ),
            InsightsFilter.Lens("XF23mm F2 R WR"), InsightsFilter.FocalLength(35.0),
            InsightsFilter.Aperture(2.8), InsightsFilter.Iso(400.0), InsightsFilter.Shutter(1.0 / 250),
            InsightsFilter.Hour(
                7,
            ),
            InsightsFilter.Keepers("EF50mm f/1.8 STM", null), InsightsFilter.Keepers(null, "iPhone X"),
        )
        filters.forEach { assertEquals(it, InsightsFilter.decode(it.encode())) }
        assertNull(InsightsFilter.decode("colour:red"))
    }

    @Test
    fun theHourIsTheCamerasClock() {
        val utcNoon = 1_718_366_400L // 2024-06-14 12:00 UTC
        // DateTimeOriginal first, then the photo's own offset, then this device's zone.
        assertEquals(9, PhotoInsights.hour(utcNoon - 3 * 3600, utcNoon, 7200) { 0 })
        assertEquals(14, PhotoInsights.hour(null, utcNoon, 7200) { 0 })
        assertEquals(7, PhotoInsights.hour(null, utcNoon, null) { -5 * 3600 })
    }

    private companion object {
        const val DELTA = 1e-9
        const val STEP = 1.07
    }
}
