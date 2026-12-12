/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import com.nextcloud.photos.core.model.FilmStyle
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The beat a memory film is cut to (as photos-apple `FilmRhythm`): seconds per [beat], the film time of a beat
 * ([phase]), and whether it comes from music ([isMusical]: cuts land on its beats) or is a steady rhythm.
 */
data class FilmRhythm(val beat: Double, val phase: Double, val isMusical: Boolean) {
    /** Beats per minute. */
    val tempo: Double get() = SECONDS_PER_MINUTE / beat

    /** How long a picture is shown, in beats: 2, 4, 8 or 16, closest to about 3.4 s. */
    val beatsPerShot: Int get() = beatsPerShot(DEFAULT_SHOT_SECONDS)

    /** The whole number of beats (2, 4, 8 or 16) closest to [target] seconds: a style's pacing. */
    fun beatsPerShot(target: Double): Int = SHOT_BEATS.minBy { abs(it * beat - target) }

    /** The first beat at or after [time]. */
    fun beatAtOrAfter(time: Double): Double {
        if (beat <= 0) return time
        return phase + ceil((time - phase) / beat) * beat
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60.0
        private const val DEFAULT_SHOT_SECONDS = 3.4
        private val SHOT_BEATS = listOf(2, 4, 8, 16)

        /** 75 beats a minute, four to a picture: 3.2 s per picture. */
        val STEADY = FilmRhythm(beat = 0.8, phase = 0.0, isMusical = false)
    }
}

/** What a shot is: a photo, a Live Photo whose motion plays at its start, or a video played inline. */
sealed interface FilmShotKind {
    data object Photo : FilmShotKind

    /** A Live Photo: its motion ([motion] seconds) plays at the start of its shot. */
    data class LivePhoto(val motion: Double) : FilmShotKind

    /** A video, played inline for its [duration] seconds (at most [FilmPlan.LONGEST_CLIP]). */
    data class Video(val duration: Double) : FilmShotKind
}

/**
 * A picture or clip of a memory film (as photos-apple `FilmShot`).
 *
 * @param time capture time, epoch milliseconds (the order)
 * @param day the day it was taken (where it was taken, TL-2): a new day is a new chapter
 * @param aspectRatio width / height
 */
data class FilmShot(
    val fileId: Long,
    val time: Long,
    val day: LocalDate,
    val kind: FilmShotKind = FilmShotKind.Photo,
    val aspectRatio: Double = DEFAULT_ASPECT,
    val isFavorite: Boolean = false,
    val location: GeoPoint? = null,
    val place: String? = null,
) {
    val isVideo: Boolean get() = kind is FilmShotKind.Video

    companion object {
        const val DEFAULT_ASPECT = 4.0 / 3
    }
}

/** What a segment of a film shows. */
sealed interface FilmContent {
    /** The title over the cover picture ([FilmPlan.cover]). */
    data object Title : FilmContent

    /** `FilmPlan.shots[index]`. */
    data class Shot(val index: Int) : FilmContent

    /** A flight over the map from one stop of a trip to the next. */
    data class Flight(val from: GeoPoint, val to: GeoPoint, val fromName: String?, val toName: String?) : FilmContent

    /** The year in review's card at [index]. */
    data class Card(val index: Int) : FilmContent
}

/**
 * One part of a film. It fades in over the previous one for [transition] seconds (0: a cut on the beat); [seed]
 * varies the camera move.
 */
data class FilmSegment(
    val content: FilmContent,
    val start: Double,
    val duration: Double,
    val transition: Double,
    val seed: Int,
) {
    val end: Double get() = start + duration
}

/**
 * What is on screen at one moment: [segment] at [opacity] (the incoming segment of a cross-fade over the outgoing
 * one); [progress] 0…1 through its time on screen (with the cross-fades at both ends) drives the camera; [elapsed]
 * seconds since it started (a clip's position).
 */
data class FilmLayer(val segment: Int, val opacity: Double, val progress: Double, val elapsed: Double)

/**
 * A memory film's timeline (as photos-apple `FilmPlan`, SPEC §8 / iOS §15.1, §16.6): which picture is on screen when,
 * cut to the music's beat or a steady rhythm, with a title first and, for trips, map flights between the stops. Pure
 * timing: the player and the video export both render it with [layers], so they show the same film.
 */
data class FilmPlan(
    val shots: List<FilmShot>,
    val segments: List<FilmSegment>,
    val rhythm: FilmRhythm,
    /** The picture under the title. */
    val cover: Int?,
    val style: FilmStyle = FilmStyle.STANDARD,
) {
    val duration: Double get() = segments.lastOrNull()?.end ?: 0.0

    /** The segment on screen at [time] (the incoming one during a cross-fade). */
    fun segmentIndex(time: Double): Int? {
        if (segments.isEmpty()) return null
        if (time <= 0) return 0
        return segments.indexOfLast { it.start <= time }.coerceAtLeast(0)
    }

    /** The layers to draw at [time], bottom first: the outgoing segment under a fading-in one, or one segment. */
    fun layers(time: Double): List<FilmLayer> {
        val index = segmentIndex(time) ?: return emptyList()
        val current = segments[index]
        val into = time - current.start
        return if (index > 0 && current.transition > 0 && into < current.transition) {
            listOf(layer(index - 1, time, 1.0), layer(index, time, max(0.0, into / current.transition)))
        } else {
            listOf(layer(index, time, 1.0))
        }
    }

    /** How bright the film is at [time]: it fades in from black and out to black at the end. */
    fun brightness(time: Double): Double {
        val total = duration
        if (total <= 0) return 0.0
        val fadeIn = (time / FADE_IN).coerceIn(0.0, 1.0)
        val fadeOut = ((total - time) / FADE).coerceIn(0.0, 1.0)
        return min(fadeIn, fadeOut)
    }

    private fun layer(index: Int, time: Double, opacity: Double): FilmLayer {
        val segment = segments[index]
        val next = segments.getOrNull(index + 1)?.transition ?: 0.0
        val visible = segment.duration + next
        val elapsed = time - segment.start
        val progress = if (visible > 0) (elapsed / visible).coerceIn(0.0, 1.0) else 0.0
        return FilmLayer(index, opacity, progress, elapsed)
    }

    /** The start of the segment after the one at [time] (Skip), or null at the last one. */
    fun nextStart(time: Double): Double? {
        val index = segmentIndex(time) ?: return null
        return segments.getOrNull(index + 1)?.start
    }

    /** Back: the start of the segment on screen, or of the one before when it has just begun (as a music player). */
    fun previousStart(time: Double): Double {
        val index = segmentIndex(time) ?: return 0.0
        if (time - segments[index].start > 1 || index == 0) return segments[index].start
        return segments[index - 1].start
    }

    /** The pictures needed soon after [time], for loading ahead. */
    fun upcomingShots(time: Double, within: Double): List<Int> = segments
        .filter { it.end >= time && it.start <= time + within }
        .mapNotNull { shotIndex(it) }

    /** The shot a segment shows (the cover for the title). */
    fun shotIndex(segment: FilmSegment): Int? = when (val content = segment.content) {
        is FilmContent.Shot -> content.index
        FilmContent.Title -> cover
        is FilmContent.Flight, is FilmContent.Card -> null
    }

    companion object {
        /** At most this many pictures: a film is a highlight, not the whole memory. */
        const val SHOT_LIMIT = 60

        /** Clips play at most this long. */
        const val LONGEST_CLIP = 10.0

        /** Clips play at least this long (shorter ones hold their last frame). */
        const val SHORTEST_CLIP = 2.0

        /** A Live Photo's motion: about three seconds. */
        const val LIVE_MOTION = 3.0

        /** At most this many map flights in a film. */
        const val FLIGHT_LIMIT = 6

        /** Stops closer than this are not worth a flight. */
        const val FLIGHT_MINIMUM_KM = 30.0

        /** The film fades out to black at the end over this long. */
        const val FADE = 1.2

        /** … and fades in from black over this long. */
        const val FADE_IN = 0.6

        /** A slideshow's film keeps at most this many pictures (as iOS `SharedFilm.pictureLimit`). */
        const val PICTURE_LIMIT = 200

        /** The title lasts about one and a half pictures. */
        private const val TITLE_SHOTS = 1.5

        /** The steady cross-fade of card films. */
        private const val CARD_CROSSFADE = 0.8

        /**
         * The film of a memory's pictures (in the order they were taken). [flights]: trips fly over the map between
         * their stops. [style] sets the pacing and transitions. [keepsOrder]: a slideshow's photos, all of them (up to
         * [PICTURE_LIMIT]) in the order given, instead of the memory's highlights.
         */
        @Suppress("LongMethod", "CyclomaticComplexMethod")
        fun of(
            shots: List<FilmShot>,
            cover: Long? = null,
            rhythm: FilmRhythm = FilmRhythm.STEADY,
            flights: Boolean = false,
            style: FilmStyle = FilmStyle.STANDARD,
            keepsOrder: Boolean = false,
        ): FilmPlan {
            val chosen = if (keepsOrder) shots.take(PICTURE_LIMIT) else select(shots, SHOT_LIMIT)
            val coverIndex = cover?.let { id -> chosen.indexOfFirst { it.fileId == id }.takeIf { it >= 0 } }
                ?: if (chosen.isEmpty()) null else chosen.size / 2
            if (chosen.isEmpty()) return FilmPlan(chosen, emptyList(), rhythm, coverIndex, style)

            val beat = rhythm.beat
            val shotBeats = rhythm.beatsPerShot(style.shotSeconds)
            val crossfade = if (rhythm.isMusical) beat * style.musicalDissolveBeats else style.steadyCrossfade
            // The first cut lands on a beat, after a title that lasts about one and a half pictures.
            var time = rhythm.beatAtOrAfter(shotBeats * beat * TITLE_SHOTS)
            val segments = mutableListOf(FilmSegment(FilmContent.Title, 0.0, time, 0.0, 0))

            val stopOf = if (flights) stopIndexes(chosen) else emptyMap()
            var flightsLeft = FLIGHT_LIMIT
            for ((index, shot) in chosen.withIndex()) {
                val previous = chosen.getOrNull(index - 1)
                // A new day or a new stop is a new chapter: it dissolves in; within a chapter, music cuts on the beat.
                val newChapter = previous == null || previous.day != shot.day
                val flight = if (flightsLeft > 0 && previous != null) flight(stopOf, index, previous, shot) else null
                if (flight != null) {
                    flightsLeft--
                    val length = shotBeats * beat
                    segments += FilmSegment(flight, time, length, crossfade, segments.size)
                    time += length
                }
                var beats = shotBeats
                val factor = style.favouriteFactor
                if (shot.isFavorite && factor > 1 && beats * factor * beat <= style.longestFavourite) beats *= factor
                val length = when (val kind = shot.kind) {
                    is FilmShotKind.Video -> {
                        val wanted = kind.duration.coerceIn(SHORTEST_CLIP, LONGEST_CLIP)
                        max(beat, floor(wanted / beat) * beat)
                    }

                    is FilmShotKind.LivePhoto -> max(beats * beat, ceil(kind.motion / beat) * beat + beat)

                    FilmShotKind.Photo -> beats * beat
                }
                val dissolves = !rhythm.isMusical || newChapter || index == 0 || !style.cutsWithinChapter
                segments += FilmSegment(FilmContent.Shot(index), time, length, if (dissolves) crossfade else 0.0, index)
                time += length
            }
            // The last picture stays a little longer while the film fades out.
            val last = segments.last()
            segments[segments.lastIndex] = last.copy(duration = last.duration + FADE)
            return FilmPlan(chosen, segments, rhythm, coverIndex, style)
        }

        /** A film of prepared cards (the year in review): each card about one picture long, cross-faded. */
        fun ofCards(count: Int, rhythm: FilmRhythm = FilmRhythm.STEADY): FilmPlan {
            val length = rhythm.beatsPerShot * rhythm.beat
            val crossfade = if (rhythm.isMusical) rhythm.beat else CARD_CROSSFADE
            val segments = (0 until count).map { index ->
                FilmSegment(FilmContent.Card(index), index * length, length, if (index == 0) 0.0 else crossfade, index)
            }.toMutableList()
            if (segments.isNotEmpty()) {
                segments[segments.lastIndex] = segments.last().let { it.copy(duration = it.duration + FADE) }
            }
            return FilmPlan(emptyList(), segments, rhythm, null)
        }

        /**
         * A time-lapse of [count] cards ("Through the years", as iOS `FilmPlan(timeLapse:)`): the first (the title)
         * stays [firstHold] seconds, the last [lastHold], the others [hold]; each dissolves into the next over
         * [crossfade] (at least 0.8 s out of the title).
         */
        fun ofTimeLapse(count: Int, hold: Double, crossfade: Double, firstHold: Double, lastHold: Double): FilmPlan {
            var time = 0.0
            val segments = (0 until count).map { index ->
                val length = when (index) {
                    0 -> firstHold
                    count - 1 -> lastHold
                    else -> hold
                }
                val fade = when (index) {
                    0 -> 0.0
                    1 -> max(crossfade, CARD_CROSSFADE)
                    else -> crossfade
                }
                FilmSegment(FilmContent.Card(index), time, length, fade, index).also { time += length }
            }.toMutableList()
            if (segments.isNotEmpty()) {
                segments[segments.lastIndex] = segments.last().let { it.copy(duration = it.duration + FADE) }
            }
            return FilmPlan(emptyList(), segments, FilmRhythm(hold, 0.0, isMusical = false), null)
        }

        /** The pictures of a long memory: favourites first, then evenly through the rest, in the order taken. */
        fun select(shots: List<FilmShot>, limit: Int): List<FilmShot> {
            val sorted = shots.sortedBy { it.time }
            if (sorted.size <= limit) return sorted
            val chosen = sorted.indices.filter { sorted[it].isFavorite }.take(limit / 2).toMutableSet()
            val rest = sorted.indices.filter { it !in chosen }
            val wanted = limit - chosen.size
            for (step in 0 until wanted) chosen += rest[step * rest.size / wanted]
            return chosen.sorted().map { sorted[it] }
        }

        private data class StopRef(val stop: Int, val centre: GeoPoint)

        /** The flight before shot [index] when it is at a stop far from the previous shot's. */
        private fun flight(stopOf: Map<Int, StopRef>, index: Int, previous: FilmShot, shot: FilmShot): FilmContent? {
            val from = stopOf[index - 1] ?: return null
            val to = stopOf[index] ?: return null
            if (from.stop == to.stop || TravelRoute.distance(from.centre, to.centre) < FLIGHT_MINIMUM_KM) return null
            return FilmContent.Flight(from.centre, to.centre, previous.place, shot.place)
        }

        /** The stop of each located picture. */
        private fun stopIndexes(shots: List<FilmShot>): Map<Int, StopRef> {
            val located = mutableListOf<Int>()
            val points = mutableListOf<TravelRoute.Point>()
            shots.forEachIndexed { index, shot ->
                val location = shot.location ?: return@forEachIndexed
                located += index
                points += TravelRoute.Point(location, shot.time, shot.place)
            }
            val result = HashMap<Int, StopRef>()
            TravelRoute.stops(points).forEachIndexed { number, stop ->
                for (member in stop.members) result[located[member]] = StopRef(number, stop.centre)
            }
            return result
        }
    }
}

/**
 * A shot of an index item (as iOS `FilmShot(MediaItem)`): videos play for their [durationMs] (the longest clip while
 * it is unknown); a Live Photo or an Android motion photo plays its motion when [hasMotion] (its motion file is
 * there); [day] is where it was taken (TL-2).
 */
fun MediaItem.filmShot(day: LocalDate, durationMs: Long?, hasMotion: Boolean): FilmShot {
    val kind = when {
        this.kind == MediaKind.VIDEO ->
            FilmShotKind.Video(durationMs?.let { it / MILLIS_PER_SECOND } ?: FilmPlan.LONGEST_CLIP)

        hasMotion -> FilmShotKind.LivePhoto(FilmPlan.LIVE_MOTION)

        else -> FilmShotKind.Photo
    }
    val ratio = width?.let { w -> height?.takeIf { it > 0 }?.let { h -> w.toDouble() / h } }?.takeIf { it > 0 }
    return FilmShot(
        fileId = fileId,
        time = captureTime * MILLIS_PER_SECOND.toLong(),
        day = day,
        kind = kind,
        aspectRatio = ratio ?: FilmShot.DEFAULT_ASPECT,
        isFavorite = favorite,
        location = GeoPoint.of(latitude, longitude),
        place = place?.takeIf { it.isNotBlank() },
    )
}

private const val MILLIS_PER_SECOND = 1_000.0
