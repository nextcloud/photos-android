/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.model.FilmStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Film styles, their looks and scores (ported from photos-apple `FilmStyleTests`), the synth and beat detection. */
class FilmStyleTest {
    private fun shots(count: Int, favourite: Int? = null, days: Int = 1) = (0 until count).map { index ->
        val seconds = 1_700_000_000L + (index % days) * 86_400L + index * 60L
        FilmShot(
            fileId = index + 1L,
            time = seconds * 1000,
            day = Instant.ofEpochSecond(seconds).atZone(ZoneOffset.UTC).toLocalDate(),
            isFavorite = index == favourite,
        )
    }

    private fun shotLengths(plan: FilmPlan) = plan.segments.filter {
        it.content is FilmContent.Shot
    }.map { it.duration }

    @Test
    fun cinematicIsTheStandardFilm() {
        assertEquals(FilmPlan.of(shots(5)).segments, FilmPlan.of(shots(5), style = FilmStyle.CINEMATIC).segments)
        assertEquals(FilmRhythm.STEADY, FilmStyle.CINEMATIC.steadyRhythm)
        assertEquals(FilmRhythm.STEADY.beatsPerShot, FilmRhythm.STEADY.beatsPerShot(FilmStyle.CINEMATIC.shotSeconds))
    }

    @Test
    fun upbeatCutsFasterAndCalmSlowerThanCinematic() {
        fun averageShot(style: FilmStyle): Double =
            shotLengths(FilmPlan.of(shots(8), rhythm = style.steadyRhythm, style = style)).dropLast(1).average()
        assertTrue(averageShot(FilmStyle.UPBEAT) < averageShot(FilmStyle.CINEMATIC) * 0.7)
        assertTrue(averageShot(FilmStyle.CALM) > averageShot(FilmStyle.CINEMATIC) * 1.3)
        val music = FilmRhythm(0.5, 0.0, true)
        val upbeat = shotLengths(FilmPlan.of(shots(4), rhythm = music, style = FilmStyle.UPBEAT)).first()
        val calm = shotLengths(FilmPlan.of(shots(4), rhythm = music, style = FilmStyle.CALM)).first()
        assertTrue(upbeat < calm)
        assertEquals((upbeat / 0.5).roundToInt().toDouble(), upbeat / 0.5, 1e-9)
    }

    @Test
    fun calmDissolvesEveryPictureEvenToMusicAndUpbeatCutsOnTheBeat() {
        val music = FilmRhythm(0.6, 0.0, true)
        val calm = FilmPlan.of(shots(5), rhythm = music, style = FilmStyle.CALM)
        val upbeat = FilmPlan.of(shots(5), rhythm = music, style = FilmStyle.UPBEAT)
        assertTrue(calm.segments.drop(2).all { it.transition > 1 })
        assertTrue(upbeat.segments.drop(2).all { it.transition == 0.0 })
    }

    @Test
    fun favouritesStayLongerExceptInTheCalmStyle() {
        val plain = shotLengths(FilmPlan.of(shots(3, favourite = 1), style = FilmStyle.CINEMATIC))
        assertTrue(plain[1] > plain[0])
        val calm = shotLengths(
            FilmPlan.of(shots(3, favourite = 1), rhythm = FilmStyle.CALM.steadyRhythm, style = FilmStyle.CALM),
        )
        assertEquals(calm[0], calm[1], 1e-9)
    }

    @Test
    fun aSlideshowKeepsAllItsPhotosInItsOrder() {
        val reversed = shots(80).reversed()
        val plan = FilmPlan.of(reversed, keepsOrder = true)
        assertEquals(reversed.map { it.fileId }, plan.shots.map { it.fileId })
        assertEquals(FilmPlan.SHOT_LIMIT, FilmPlan.of(reversed).shots.size)
    }

    @Test
    fun eachStylesScoreGivesItsPacing() {
        for (style in FilmStyle.entries) {
            val score = FilmScore(style.score)
            val seconds = score.rhythm.beatsPerShot(style.shotSeconds) * score.beat
            assertTrue("$style $seconds", abs(seconds - style.shotSeconds) < 0.8)
        }
    }

    // Looks

    @Test
    fun theCinematicLookChangesNothing() {
        val look = FilmStyle.CINEMATIC.look
        assertFalse(look.gradesColour)
        assertFalse(look.isAnimated)
        val (r, g, b) = look.graded(0.2, 0.5, 0.9)
        assertEquals(0.2, r, 1e-9)
        assertEquals(0.5, g, 1e-9)
        assertEquals(0.9, b, 1e-9)
    }

    @Test
    fun blackAndWhiteHasNoColourAndSuperEightIsWarm() {
        val (r, g, b) = FilmStyle.BLACK_AND_WHITE.look.graded(0.8, 0.3, 0.1)
        assertEquals(r, g, 1e-9)
        assertEquals(g, b, 1e-9)
        val warm = FilmStyle.SUPER_EIGHT.look.graded(0.5, 0.5, 0.5)
        assertTrue(warm.first > warm.third)
        assertTrue(FilmStyle.SUPER_EIGHT.look.graded(0.0, 0.0, 0.0).second > 0.02)
    }

    @Test
    fun theHomeMovieGateJittersAndFlickersTheSameEverywhere() {
        val look = FilmStyle.SUPER_EIGHT.look
        val offsets = HashSet<Pair<Double, Double>>()
        for (frame in 0 until 60) {
            val time = frame / 30.0
            val jitter = look.jitterOffset(time)
            assertEquals(jitter, look.jitterOffset(time))
            assertTrue(abs(jitter.first) <= look.jitter && abs(jitter.second) <= look.jitter * 2.5)
            assertTrue((look.overscan - 1) / 2 >= abs(jitter.second))
            val light = look.light(time)
            assertTrue(light <= 1 && light >= 1 - look.flicker)
            offsets += jitter
        }
        assertTrue(offsets.size in 21..36)
        assertEquals(0.0 to 0.0, FilmStyle.CALM.look.jitterOffset(1.3))
    }

    @Test
    fun noiseIsSplitMix64() {
        // The first value of SplitMix64 seeded with 0 is 0xE220A8397B1DCDAF.
        assertEquals((0xE220A8397B1DCDAFuL shr 11).toDouble() / (1L shl 53), FilmLook.noise(0), 0.0)
    }

    // Score

    @Test
    fun scoresLoopInsideTheirLengthInTune() {
        for (mood in FilmScore.Mood.entries) {
            val score = FilmScore(mood)
            assertTrue("$mood", score.length > 20 && score.length < 80)
            assertTrue(score.notes.isNotEmpty())
            for (note in score.notes) {
                assertTrue(note.start >= 0 && note.start < score.length)
                assertTrue(note.length > 0)
                assertTrue(note.velocity > 0 && note.velocity <= 1)
                val drum = note.instrument in setOf(
                    FilmScore.Instrument.KICK,
                    FilmScore.Instrument.HAT,
                    FilmScore.Instrument.SHAKER,
                )
                if (!drum) assertTrue(note.pitch in 24..96)
            }
            assertTrue(score.rhythm.isMusical && score.rhythm.phase == 0.0)
            assertTrue(score.notes.any { it.start == 0.0 })
        }
        assertEquals(FilmScore(FilmScore.Mood.UPBEAT), FilmScore(FilmScore.Mood.UPBEAT))
        assertEquals(440.0, FilmScore.frequency(69), 1e-9)
    }

    @Test
    fun theSynthMakesOneLoopOfStereoBelowFullScale() {
        val score = FilmScore(FilmScore.Mood.AMBIENT)
        val music = ScoreSynth.render(score)
        assertEquals((score.length * ScoreSynth.SAMPLE_RATE).roundToInt(), music.left.size)
        assertEquals(music.left.size, music.right.size)
        val peak = music.left.maxOf { abs(it) }
        assertTrue(peak in 0.5f..0.8f)
        // Deterministic: the same music on every device.
        assertTrue(music.left.contentEquals(ScoreSynth.render(score).left))
        val wav = ScoreSynth.wav(music)
        assertEquals(44 + music.left.size * 4, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
    }

    // Beat detection

    @Test
    fun aClearBeatIsFoundAndNoiseHasNone() {
        // 50 analysis windows a second: the beat is a whole number of windows.
        val rate = 12_800.0
        val beat = 0.5
        val samples = FloatArray((rate * 20).toInt()) { index ->
            val sinceBeat = (index / rate - 0.1).mod(beat)
            if (index / rate >= 0.1 && sinceBeat < 0.03) (sin(2 * PI * 200 * sinceBeat) * 0.8).toFloat() else 0f
        }
        val rhythm = BeatDetection.rhythm(samples, rate)
        assertNotNull(rhythm)
        assertEquals(beat, rhythm!!.beat, 0.01)
        val offBeat = ((rhythm.phase - 0.1) / beat).let { abs(it - it.roundToInt()) }
        assertTrue("phase ${rhythm.phase}", offBeat < 0.1)
        val random = java.util.Random(1)
        assertNull(
            BeatDetection.rhythm(
                FloatArray((rate * 20).toInt()) {
                    random.nextGaussian().toFloat() * 0.1f
                },
                rate,
            ),
        )
    }
}
