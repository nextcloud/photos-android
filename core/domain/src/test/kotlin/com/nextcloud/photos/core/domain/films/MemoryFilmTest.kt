/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong

/** Memory films (ported from photos-apple `MemoryFilmTests`): camera moves, the plan cut to a rhythm, map flights. */
class MemoryFilmTest {
    private fun at(year: Int, month: Int, day: Int, hour: Int = 0): LocalDateTime =
        LocalDateTime.of(year, month, day, hour, 0)

    private fun shot(
        id: Long,
        time: LocalDateTime,
        kind: FilmShotKind = FilmShotKind.Photo,
        favorite: Boolean = false,
        location: GeoPoint? = null,
    ) = FilmShot(
        fileId = id,
        time = time.toInstant(ZoneOffset.UTC).toEpochMilli(),
        day = time.toLocalDate(),
        kind = kind,
        isFavorite = favorite,
        location = location,
    )

    private fun inside(crop: FilmCrop, outer: FilmCrop, tolerance: Double = 1e-9) =
        crop.x >= outer.x - tolerance && crop.y >= outer.y - tolerance &&
            crop.maxX <= outer.maxX + tolerance && crop.maxY <= outer.maxY + tolerance

    private fun near(expected: Double, actual: Double, tolerance: Double = 1e-9) =
        assertEquals(expected, actual, tolerance)

    // Ken Burns

    @Test
    fun landscapePhotosFillTheFrameWithTheFilmsShape() {
        val (crop, fits) = KenBurns.base(4.0 / 3, 16.0 / 9)
        assertFalse(fits)
        near(1.0, crop.width)
        near(16.0 / 9, crop.width * 4 / 3 / crop.height)
        near(0.5, crop.midY)
    }

    @Test
    fun portraitPhotosInALandscapeFilmAreShownWholeOverABlur() {
        val (crop, fits) = KenBurns.base(3.0 / 4, 16.0 / 9)
        assertTrue(fits)
        near(1.0, crop.height)
        assertTrue(crop.width > 1)
        near(0.5, crop.midX)
        assertFalse(KenBurns.base(3.0 / 4, 9.0 / 16).second)
    }

    @Test
    fun theCameraMovesTowardsTheFacesAndStaysInsideThePicture() {
        val face = FilmCrop(0.7, 0.2, 0.12, 0.16)
        for (seed in 0 until 6) {
            val motion = KenBurns.motion(4.0 / 3, 16.0 / 9, face, seed, still = false)
            assertTrue("seed $seed", inside(motion.from, FilmCrop.FULL) && inside(motion.to, FilmCrop.FULL))
            val close = if (motion.from.width < motion.to.width) motion.from else motion.to
            assertTrue("seed $seed", close.midX > 0.5)
            near(16.0 / 9, close.width * 4 / 3 / close.height, 1e-6)
        }
        val zoomIn = KenBurns.motion(4.0 / 3, 16.0 / 9, face, 0, still = false)
        assertTrue(zoomIn.to.width < zoomIn.from.width)
        val pullBack = KenBurns.motion(4.0 / 3, 16.0 / 9, face, 1, still = false)
        assertTrue(pullBack.from.width < pullBack.to.width)
    }

    @Test
    fun aFocusTooLargeToZoomInOnKeepsItInView() {
        val group = FilmCrop(0.05, 0.1, 0.9, 0.7)
        val motion = KenBurns.motion(4.0 / 3, 16.0 / 9, group, 0, still = false)
        assertTrue(motion.to.width >= 0.9 - 1e-9)
    }

    @Test
    fun reduceMotionKeepsTheCameraStill() {
        val motion = KenBurns.motion(4.0 / 3, 16.0 / 9, FilmCrop(0.1, 0.1, 0.1, 0.1), 2, still = true)
        assertEquals(motion.from, motion.to)
        assertEquals(motion.from, motion.crop(0.5))
    }

    @Test
    fun theMoveIsEasedAndClamped() {
        val motion = KenBurns.Motion(FilmCrop.FULL, FilmCrop(0.5, 0.5, 0.5, 0.5), false)
        assertEquals(FilmCrop.FULL, motion.crop(-1.0))
        assertEquals(motion.to, motion.crop(2.0))
        near(0.25, motion.crop(0.5).x)
        assertTrue(motion.crop(0.1).x < 0.05)
    }

    @Test
    fun facesInRoundPicturesAreSquareAndInsideThePhoto() {
        val face = FilmCrop(0.6, 0.1, 0.2, 0.3)
        for (aspect in listOf(4.0 / 3, 3.0 / 4, 1.0, 3.0)) {
            val square = KenBurns.square(face, aspect)
            near(square.height, square.width * aspect)
            assertTrue("aspect $aspect", inside(square, FilmCrop.FULL))
        }
        val whole = KenBurns.square(FilmCrop.FULL, 2.0)
        near(1.0, whole.height)
        near(0.5, whole.width)
    }

    // Rhythm and plan

    @Test
    fun shotsLastAWholeNumberOfBeatsAtACalmPace() {
        assertEquals(4, FilmRhythm.STEADY.beatsPerShot)
        assertEquals(8, FilmRhythm(0.5, 0.0, true).beatsPerShot)
        assertEquals(4, FilmRhythm(60.0 / 90, 0.0, true).beatsPerShot)
        assertEquals(16, FilmRhythm(0.25, 0.0, true).beatsPerShot)
        val rhythm = FilmRhythm(0.5, 0.2, true)
        near(1.2, rhythm.beatAtOrAfter(1.0))
        near(1.2, rhythm.beatAtOrAfter(1.2))
    }

    @Test
    fun aFilmOpensWithItsTitleAndCutsOnTheBeat() {
        val rhythm = FilmRhythm(0.5, 0.1, true)
        val shots = (0 until 6).map { shot(it + 1L, at(2025, 7, 1, 10 + it)) }
        val plan = FilmPlan.of(shots, cover = 3, rhythm = rhythm)
        assertEquals(FilmContent.Title, plan.segments.first().content)
        assertEquals(2, plan.cover)
        for (segment in plan.segments.drop(1)) {
            val beats = (segment.start - rhythm.phase) / rhythm.beat
            near(beats.roundToLong().toDouble(), beats, 1e-6)
        }
        near(rhythm.beat, plan.segments[1].transition)
        near(0.0, plan.segments[2].transition)
        for ((a, b) in plan.segments.zipWithNext()) near(a.end, b.start)
        near(8 * 0.5 + FilmPlan.FADE, plan.segments.last().duration)
    }

    @Test
    fun withoutMusicEveryPictureDissolvesInASteadyRhythm() {
        val plan = FilmPlan.of((0 until 4).map { shot(it + 1L, at(2025, 7, 1, 10 + it)) })
        for (segment in plan.segments.drop(1)) near(0.8, segment.transition)
        near(3.2, plan.segments[2].duration)
    }

    @Test
    fun favouritesStayLongerAndVideosPlayTheirLength() {
        val shots = listOf(
            shot(1, at(2025, 7, 1, 10), favorite = true),
            shot(2, at(2025, 7, 1, 11), FilmShotKind.Video(5.3)),
            shot(3, at(2025, 7, 1, 12), FilmShotKind.Video(60.0)),
            shot(4, at(2025, 7, 1, 13), FilmShotKind.Video(0.5)),
            shot(5, at(2025, 7, 1, 14), FilmShotKind.LivePhoto(3.0)),
        )
        val plan = FilmPlan.of(shots)
        val lengths = plan.segments.mapNotNull { s -> (s.content as? FilmContent.Shot)?.let { it.index to s.duration } }
            .toMap()
        near(6.4, lengths.getValue(0))
        near(4.8, lengths.getValue(1))
        near(9.6, lengths.getValue(2))
        near(1.6, lengths.getValue(3))
        assertTrue(lengths.getValue(4) >= 3.2 && lengths.getValue(4) < 3.2 + 1 + FilmPlan.FADE + 0.01)
    }

    @Test
    fun longMemoriesKeepTheirFavouritesAndASpreadOfTheRest() {
        val start = at(2025, 1, 1)
        val shots = (0 until 200).map { shot(it.toLong(), start.plusHours(it.toLong()), favorite = it % 50 == 7) }
        val chosen = FilmPlan.select(shots, 60)
        assertEquals(60, chosen.size)
        assertEquals(setOf(7L, 57L, 107L, 157L), chosen.filter { it.isFavorite }.map { it.fileId }.toSet())
        assertEquals(chosen.sortedBy { it.time }, chosen)
        assertEquals(0L, chosen.first().fileId)
        assertTrue(chosen.last().fileId > 180)
    }

    @Test
    fun layersCrossFadeAndTheFilmFadesInAndOut() {
        val plan = FilmPlan.of((0 until 3).map { shot(it + 1L, at(2025, 7, 1, 10 + it)) })
        val second = plan.segments[2]
        val during = plan.layers(second.start + second.transition / 2)
        assertEquals(listOf(1, 2), during.map { it.segment })
        near(0.5, during[1].opacity)
        near(1.0, during[0].opacity)
        assertEquals(listOf(2), plan.layers(second.start + second.transition + 0.1).map { it.segment })
        assertTrue(during[0].progress > 0.5 && during[0].progress < 1)
        near(0.0, plan.brightness(0.0))
        near(1.0, plan.brightness(1.0))
        near(0.0, plan.brightness(plan.duration))
    }

    @Test
    fun skipAndBackMoveBetweenSegments() {
        val plan = FilmPlan.of((0 until 3).map { shot(it + 1L, at(2025, 7, 1, 10 + it)) })
        val first = plan.segments[1]
        assertEquals(first.start, plan.nextStart(0.0))
        near(first.start, plan.previousStart(first.start + 2))
        near(0.0, plan.previousStart(first.start + 0.5))
        assertNull(plan.nextStart(plan.duration - 0.1))
        assertEquals(0, plan.segmentIndex(-1.0))
        assertEquals(listOf(plan.cover), plan.upcomingShots(0.0, 1.0))
    }

    @Test
    fun tripsFlyBetweenDistantStopsOnly() {
        val lisbon = GeoPoint(38.72, -9.14)
        val sintra = GeoPoint(38.80, -9.38)
        val porto = GeoPoint(41.15, -8.61)
        val shots = (0 until 4).map { shot(it + 1L, at(2025, 7, 1, 8 + it), location = lisbon) } +
            shot(5, at(2025, 7, 1, 13), location = sintra) +
            (0 until 3).map { shot(it + 6L, at(2025, 7, 3, 10 + it), location = porto) }
        val plan = FilmPlan.of(shots, flights = true)
        val flights = plan.segments.filter { it.content is FilmContent.Flight }
        assertEquals(1, flights.size)
        val flight = flights[0].content as FilmContent.Flight
        assertTrue(TravelRoute.distance(flight.from, lisbon) < 25)
        assertTrue(TravelRoute.distance(flight.to, porto) < 1)
        val index = plan.segments.indexOf(flights[0])
        assertEquals(FilmContent.Shot(5), plan.segments[index + 1].content)
        assertEquals(plan.segments.size - 1, FilmPlan.of(shots, flights = false).segments.size)
    }

    @Test
    fun cardFilmsShowEachCardForAboutAPicture() {
        val plan = FilmPlan.ofCards(5)
        assertEquals((0 until 5).map { FilmContent.Card(it) }, plan.segments.map { it.content })
        near(0.0, plan.segments[0].transition)
        near(5 * 3.2 + FilmPlan.FADE, plan.duration)
    }

    @Test
    fun filmShotsComeFromIndexItems() {
        val video = item(1, "video/mp4", MediaKind.VIDEO)
        assertEquals(FilmShotKind.Video(7.0), video.filmShot(LocalDate.of(2025, 7, 1), 7_000, false).kind)
        assertEquals(
            FilmShotKind.Video(FilmPlan.LONGEST_CLIP),
            video.filmShot(LocalDate.of(2025, 7, 1), null, false).kind,
        )
        val live = item(2, "image/heic", MediaKind.IMAGE).copy(livePhotoPeer = 3, latitude = 0.0, longitude = 0.0)
        assertEquals(
            FilmShotKind.LivePhoto(FilmPlan.LIVE_MOTION),
            live.filmShot(LocalDate.of(2025, 7, 1), null, true).kind,
        )
        assertEquals(FilmShotKind.Photo, live.filmShot(LocalDate.of(2025, 7, 1), null, false).kind)
        assertNull(live.filmShot(LocalDate.of(2025, 7, 1), null, true).location)
        // An Android motion photo (the video inside the JPEG, no peer) moves too.
        val motionPhoto = item(4, "image/jpeg", MediaKind.IMAGE)
        assertEquals(
            FilmShotKind.LivePhoto(FilmPlan.LIVE_MOTION),
            motionPhoto.filmShot(LocalDate.of(2025, 7, 1), null, true).kind,
        )
        near(16.0 / 9, video.filmShot(LocalDate.of(2025, 7, 1), null, false).aspectRatio)
    }

    // Map flight

    @Test
    fun theFlightStartsOverTheFirstStopAndEndsOverTheSecond() {
        val from = MapPoint(0.2, 0.6)
        val to = MapPoint(0.8, 0.4)
        val start = MapFlight.camera(0.0, from, to, still = false)
        val middle = MapFlight.camera(0.5, from, to, still = false)
        val end = MapFlight.camera(1.0, from, to, still = false)
        assertTrue(start.width < 1 && abs(start.midX - 0.2) < 0.1)
        assertEquals(FilmCrop.FULL, middle)
        assertTrue(abs(end.midX - 0.8) < 0.1)
        assertEquals(FilmCrop.FULL, MapFlight.camera(0.3, from, to, still = true))
        near(0.0, MapFlight.travelled(0.0))
        near(1.0, MapFlight.travelled(1.0))
        val head = MapFlight.point(1.0, from, to)
        near(0.8, head.x)
        near(0.4, head.y)
    }

    @Test
    fun theFlightsRegionHasTheFramesShapeAndRoomAroundTheStops() {
        val region = MapFlight.region(GeoPoint(38.72, -9.14), GeoPoint(41.15, -8.61), 16.0 / 9)
        assertTrue(region.latitudeSpan >= (41.15 - 38.72) * 1.8 - 1e-9)
        val squeeze = cos(region.centre.latitude * PI / 180)
        near(16.0 / 9, region.longitudeSpan * squeeze / region.latitudeSpan, 1e-6)
        val lisbon = MapFlight.position(GeoPoint(38.72, -9.14), region)
        assertTrue(lisbon.y > 0.5 && lisbon.x in 0.0..1.0)
    }

    private fun item(id: Long, mimeType: String, kind: MediaKind) = MediaItem(
        fileId = id, path = "/$id", name = "$id", mimeType = mimeType, kind = kind, size = 1, etag = "e",
        modifiedTime = 0, uploadTime = null, captureTime = 1_750_000_000, width = 1920, height = 1080,
        latitude = null, longitude = null, place = null, placeCountry = null, favorite = false, permissions = null,
        mountType = null, ownerId = null, hasPreview = true, blurHash = null, livePhotoPeer = null,
        isLivePhotoVideo = false, caption = null,
    )
}
