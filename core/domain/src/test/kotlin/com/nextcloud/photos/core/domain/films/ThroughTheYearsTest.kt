/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.domain.films.ThroughTheYears.Age
import com.nextcloud.photos.core.domain.films.ThroughTheYears.Eyes
import com.nextcloud.photos.core.domain.films.ThroughTheYears.Period
import com.nextcloud.photos.core.domain.films.ThroughTheYears.Point
import com.nextcloud.photos.core.domain.films.ThroughTheYears.Sample
import com.nextcloud.photos.core.domain.films.ThroughTheYears.Speed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.hypot

/** Through the years (as photos-apple `ThroughTheYearsTests`): selection, alignment, timing and ages. */
class ThroughTheYearsTest {
    private fun date(year: Int, month: Int, day: Int = 10) = LocalDate.of(year, month, day)

    private fun sample(id: Long, date: LocalDate, face: Double = 0.2, favourite: Boolean = false, x: Double = 0.4) =
        Sample(id, date, FilmCrop(x, 0.3, face, face * 1.3), favourite, aspectRatio = 1.0)

    @Test
    fun theYearsAreDividedSoTheFilmHasAGoodLength() {
        assertEquals(Period.MONTH, ThroughTheYears.period(listOf(sample(1, date(2020, 1)), sample(2, date(2023, 6)))))
        assertEquals(Period.SEASON, ThroughTheYears.period(listOf(sample(1, date(2014, 1)), sample(2, date(2023, 6)))))
        assertEquals(Period.YEAR, ThroughTheYears.period(listOf(sample(1, date(1990, 1)), sample(2, date(2023, 6)))))
        assertEquals(date(2021, 7, 1), ThroughTheYears.periodStart(date(2021, 8, 20), Period.SEASON))
        assertEquals(date(2021, 1, 1), ThroughTheYears.periodStart(date(2021, 8, 20), Period.YEAR))
    }

    @Test
    fun eachPeriodGetsItsClearestFaceOldestFirst() {
        val samples = listOf(
            sample(1, date(2021, 3, 1), face = 0.05),
            sample(2, date(2021, 3, 5), face = 0.25),
            sample(3, date(2021, 3, 9), face = 0.2, x = 0.0),
            sample(4, date(2021, 1, 9), face = 0.1),
            sample(5, date(2021, 2, 9), face = 0.1),
            sample(6, date(2021, 2, 10), face = 0.1, favourite = true),
        )
        val picks = ThroughTheYears.pick(samples, Period.MONTH)
        assertEquals(listOf(4L, 6L, 2L), picks.map { it.sample.fileId })
        assertEquals(listOf(date(2021, 1, 1), date(2021, 2, 1), date(2021, 3, 1)), picks.map { it.period })
        // The runners-up of each period, best first, for faces that cannot be lined up.
        val candidates = ThroughTheYears.candidates(samples, Period.MONTH)
        assertEquals(
            listOf(listOf(4L), listOf(6L, 5L), listOf(2L, 3L, 1L)),
            candidates.map { p ->
                p.map { it.sample.fileId }
            },
        )
        // A photo without a face box is a last resort.
        assertEquals(0.0, ThroughTheYears.score(Sample(9, date(2021, 1), null)), 0.0)
    }

    @Test
    fun longLivesAreThinnedEvenlyKeepingFirstAndLast() {
        val samples = (0 until 300).map { sample(it.toLong(), date(2000, 1).plusMonths(it.toLong())) }
        val picks = ThroughTheYears.pick(samples, Period.MONTH, limit = 50)
        assertEquals(50, picks.size)
        assertEquals(0L, picks.first().sample.fileId)
        assertEquals(299L, picks.last().sample.fileId)
        assertTrue(picks.zipWithNext().all { (a, b) -> a.period < b.period })
    }

    @Test
    fun theEyesLandLevelOnTheEyeLineAtTheSameDistance() {
        // A tilted face: the right eye lower.
        val eyes = Eyes(Point(300.0, 400.0), Point(400.0, 450.0))
        val transform = ThroughTheYears.alignment(eyes, 1920.0, 1080.0)
        val left = transform.apply(eyes.left)
        val right = transform.apply(eyes.right)
        assertEquals(left.y, right.y, EPSILON)
        assertEquals(ThroughTheYears.EYE_DISTANCE * 1080, hypot(right.x - left.x, right.y - left.y), EPSILON)
        assertEquals(960.0, (left.x + right.x) / 2, EPSILON)
        assertEquals(ThroughTheYears.EYE_LINE.y * 1080, (left.y + right.y) / 2, EPSILON)
        assertTrue(left.x < right.x)
    }

    @Test
    fun eyesAreLeftAndRightAsSeenWhateverTheDetectorCallsThem() {
        val eyes = Eyes(Point(500.0, 10.0), Point(100.0, 12.0))
        assertEquals(100.0, eyes.left.x, 0.0)
        assertEquals(500.0, eyes.right.x, 0.0)
        val estimated = Eyes.estimated(FilmCrop(0.25, 0.25, 0.5, 0.5), 1000.0, 800.0)
        assertEquals(estimated.left.y, estimated.right.y, 0.0)
        assertEquals(500.0, estimated.middle.x, EPSILON)
    }

    @Test
    fun coverageTellsHowMuchOfTheFrameThePhotoFills() {
        val centred = Eyes(Point(450.0, 420.0), Point(550.0, 420.0))
        val full = ThroughTheYears.coverage(
            ThroughTheYears.alignment(centred, 500.0, 500.0),
            1000.0,
            1000.0,
            500.0,
            500.0,
        )
        assertEquals(1.0, full, 0.0)
        val edge = Eyes(Point(0.0, 420.0), Point(100.0, 420.0))
        val partial = ThroughTheYears.coverage(
            ThroughTheYears.alignment(edge, 500.0, 500.0),
            1000.0,
            1000.0,
            500.0,
            500.0,
        )
        assertTrue(partial < 0.8)
    }

    @Test
    fun theFilmHasATitleThenOneCardPerFace() {
        val plan = ThroughTheYears.plan(10, Speed.NORMAL)
        assertEquals(11, plan.segments.size)
        assertTrue(plan.segments[0].duration > Speed.NORMAL.hold)
        assertEquals(Speed.NORMAL.crossfade, plan.segments[2].transition, 0.0)
        assertTrue(ThroughTheYears.plan(10, Speed.FAST).duration < plan.duration)
        assertTrue(ThroughTheYears.plan(10, Speed.SLOW).duration > plan.duration)
    }

    @Test
    fun theAgeIsInMonthsForBabiesAndYearsAfterwards() {
        val birthday = date(2020, 5, 3)
        assertEquals(Age(months = 6), ThroughTheYears.age(date(2020, 11, 3), birthday))
        assertEquals(Age(months = 15), ThroughTheYears.age(date(2021, 8, 3), birthday))
        assertEquals(Age(years = 5), ThroughTheYears.age(date(2026, 5, 2), birthday))
        assertNull(ThroughTheYears.age(date(2019, 1, 1), birthday))
    }

    private companion object {
        const val EPSILON = 1e-6
    }
}
