/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import com.nextcloud.photos.core.domain.places.GeoCoordinate
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs

/**
 * A recorded track: positions with times, from a GPX or KML file (SPEC §7.16 GPS track geotagging, as iOS `GeoTrack`,
 * §16.4.3). Points are sorted by time; points without a time are not kept (they cannot be matched).
 */
data class GeoTrack(val points: List<Point>, val name: String? = null) {
    /** A position at [time] (epoch milliseconds). */
    data class Point(val time: Long, val latitude: Double, val longitude: Double, val altitude: Double? = null)

    val start: Long? get() = points.firstOrNull()?.time
    val end: Long? get() = points.lastOrNull()?.time

    /** Why a file could not be read: not GPX or KML at all ([UNREADABLE]), or without a point with a time. */
    class ParseException(val reason: Reason) : Exception(reason.name) {
        enum class Reason { NO_TIMED_POINTS, UNREADABLE }
    }

    companion object {
        /** Sorted by time. */
        fun of(points: List<Point>, name: String? = null) = GeoTrack(points.sortedBy { it.time }, name)

        /**
         * Reads GPX (`trkpt`, `wpt`, `rtept` with `<time>`) or KML (`gx:Track` with `when`/`gx:coord`, placemarks
         * with a `TimeStamp` and a `Point`). Several files make one track ([merged]).
         */
        fun parse(data: ByteArray): GeoTrack {
            val handler = TrackHandler()
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = false
                // No DTDs or external entities: a track file must not make the app read other files.
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            // A file cut off after some points still gives them (as iOS).
            val failed = runCatching {
                factory.newSAXParser().parse(InputSource(ByteArrayInputStream(data)), handler)
            }.isFailure
            handler.finishTrack()
            if (failed && handler.points.isEmpty()) throw ParseException(ParseException.Reason.UNREADABLE)
            if (handler.points.isEmpty()) throw ParseException(ParseException.Reason.NO_TIMED_POINTS)
            return of(handler.points, handler.name)
        }

        fun merged(tracks: List<GeoTrack>): GeoTrack = of(
            tracks.flatMap {
                it.points
            },
            tracks.firstNotNullOfOrNull { it.name },
        )

        /** ISO 8601 times as GPX and KML write them (with or without fractions, `Z` or an offset), epoch ms. */
        fun time(text: String): Long? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            return runCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
                // Without a zone: GPX requires UTC.
                .recoverCatching { LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC).toEpochMilli() }
                .recoverCatching { Instant.parse(trimmed).toEpochMilli() }
                .getOrNull()
        }

        internal fun valid(latitude: Double, longitude: Double): Boolean =
            abs(latitude) <= MAX_LATITUDE && abs(longitude) <= MAX_LONGITUDE && !(latitude == 0.0 && longitude == 0.0)

        private const val MAX_LATITUDE = 90.0
        private const val MAX_LONGITUDE = 180.0
    }
}

/** SAX handler for GPX and KML (as iOS `TrackParser`). */
private class TrackHandler : DefaultHandler() {
    val points = mutableListOf<GeoTrack.Point>()
    var name: String? = null
    private val text = StringBuilder()
    private val path = ArrayDeque<String>()

    // GPX point being read.
    private var latitude: Double? = null
    private var longitude: Double? = null
    private var elevation: Double? = null
    private var time: Long? = null

    // KML gx:Track: `when` and `gx:coord` come as two lists of the same length.
    private val whens = mutableListOf<Long?>()
    private val coords = mutableListOf<Triple<Double, Double, Double?>>()

    // KML placemark.
    private var placemarkTime: Long? = null
    private var placemarkCoordinate: Triple<Double, Double, Double?>? = null

    private fun local(name: String) = name.substringAfterLast(':')

    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
        val element = local(qName)
        path.addLast(element)
        text.clear()
        when (element) {
            "trkpt", "wpt", "rtept" -> {
                latitude = attributes.getValue("lat")?.trim()?.toDoubleOrNull()
                longitude = attributes.getValue("lon")?.trim()?.toDoubleOrNull()
                elevation = null
                time = null
            }

            "Placemark" -> {
                placemarkTime = null
                placemarkCoordinate = null
            }

            "Track" -> {
                whens.clear()
                coords.clear()
            }
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        text.appendRange(ch, start, start + length)
    }

    @Suppress("CyclomaticComplexMethod") // one branch per element, as the iOS parser
    override fun endElement(uri: String?, localName: String?, qName: String) {
        val element = local(qName)
        val value = text.toString().trim()
        val parent = path.elementAtOrNull(path.size - 2)
        when (element) {
            "ele" -> elevation = value.toDoubleOrNull()

            "time" -> time = GeoTrack.time(value)

            "name" -> if (name == null && parent in NAMED) name = value.ifEmpty { null }

            "trkpt", "wpt", "rtept" -> {
                point(latitude, longitude, time)?.let { points += it }
            }

            "when" -> if (parent == "Track") whens += GeoTrack.time(value) else placemarkTime = GeoTrack.time(value)

            "coord" -> {
                val parts = value.split(' ', ',').mapNotNull { it.toDoubleOrNull() }
                if (parts.size >= 2) coords += Triple(parts[1], parts[0], parts.getOrNull(2))
            }

            "coordinates" -> if ("Point" in path) {
                val parts = value.split(',').mapNotNull { it.trim().toDoubleOrNull() }
                if (parts.size >= 2) placemarkCoordinate = Triple(parts[1], parts[0], parts.getOrNull(2))
            }

            "Track" -> finishTrack()

            "Placemark" -> {
                val at = placemarkTime
                val coordinate = placemarkCoordinate
                if (at != null && coordinate != null && GeoTrack.valid(coordinate.first, coordinate.second)) {
                    points += GeoTrack.Point(at, coordinate.first, coordinate.second, coordinate.third)
                }
            }
        }
        if (path.isNotEmpty()) path.removeLast()
        text.clear()
    }

    /** The GPX point being read, when it has a valid position and a time. */
    private fun point(lat: Double?, lon: Double?, at: Long?): GeoTrack.Point? {
        if (lat == null || lon == null || at == null) return null
        return if (GeoTrack.valid(lat, lon)) GeoTrack.Point(at, lat, lon, elevation) else null
    }

    private companion object {
        /** The elements whose `name` is the track's. */
        val NAMED = setOf("trk", "metadata", "Document")
    }

    fun finishTrack() {
        for ((at, coord) in whens.zip(coords)) {
            if (at == null || !GeoTrack.valid(coord.first, coord.second)) continue
            points += GeoTrack.Point(at, coord.first, coord.second, coord.third)
        }
        whens.clear()
        coords.clear()
    }
}

/** A photo to geotag: when it was taken (epoch seconds) and where it is now, if anywhere. */
data class TrackPhoto(val fileId: Long, val time: Long, val latitude: Double? = null, val longitude: Double? = null) {
    val hasLocation: Boolean get() = latitude != null && longitude != null
}

/** Finds positions for photos in a track by time (SPEC §7.16, as iOS `GeoTagger`). */
object GeoTagger {
    /**
     * A photo's position from the track: [distance] seconds from the nearest point, [interpolated] between two
     * points rather than taken from one.
     */
    data class Match(
        val fileId: Long,
        val latitude: Double,
        val longitude: Double,
        val altitude: Double?,
        val distance: Long,
        val interpolated: Boolean,
    )

    const val DEFAULT_TOLERANCE = 5 * 60L
    const val INTERPOLATION_GAP = 15 * 60L
    const val MIN_TOLERANCE_MINUTES = 1
    const val MAX_TOLERANCE_MINUTES = 60
    const val QUARTER_HOUR = 900L

    /** ±14 hours in quarter hours. */
    const val MAX_OFFSET_STEPS = 56

    /**
     * Positions for [photos]: [offset] seconds are added to each capture time before matching (the camera clock's
     * error or its zone); [tolerance] is the longest time between a photo and the nearest track point; two points
     * further apart than [interpolationGap] are not interpolated between (a gap in the recording, a train ride).
     */
    fun match(
        photos: List<TrackPhoto>,
        track: GeoTrack,
        offset: Long = 0,
        tolerance: Long = DEFAULT_TOLERANCE,
        interpolationGap: Long = INTERPOLATION_GAP,
    ): List<Match> {
        val points = track.points
        if (points.isEmpty()) return emptyList()
        val times = points.map { it.time / MILLIS.toDouble() }
        return photos.mapNotNull {
            match(it, (it.time + offset).toDouble(), points, times, tolerance, interpolationGap)
        }
    }

    /** One photo taken at [t] (seconds, corrected). */
    @Suppress("LongParameterList") // the track, its times and the two limits
    private fun match(
        photo: TrackPhoto,
        t: Double,
        points: List<GeoTrack.Point>,
        times: List<Double>,
        tolerance: Long,
        interpolationGap: Long,
    ): Match? {
        // First index with time >= t.
        var low = 0
        var high = times.size
        while (low < high) {
            val mid = (low + high) / 2
            if (times[mid] < t) low = mid + 1 else high = mid
        }
        val after = low.takeIf { it < points.size }
        val before = (low - 1).takeIf { low > 0 }
        val continuous = before != null && after != null && times[after] > times[before] &&
            times[after] - times[before] <= interpolationGap
        if (continuous) {
            // Close points: the recording was continuous here, so the position between them is good enough.
            return interpolated(photo.fileId, t, points[before!!], points[after!!], times[before], times[after])
        }
        // The nearest single point.
        val nearest = listOfNotNull(before, after).minByOrNull { abs(times[it] - t) } ?: return null
        val distance = abs(times[nearest] - t)
        if (distance > tolerance) return null
        val point = points[nearest]
        return Match(photo.fileId, point.latitude, point.longitude, point.altitude, distance.toLong(), false)
    }

    @Suppress("LongParameterList") // the two points and their times
    private fun interpolated(
        fileId: Long,
        t: Double,
        p0: GeoTrack.Point,
        p1: GeoTrack.Point,
        t0: Double,
        t1: Double,
    ): Match {
        val fraction = (t - t0) / (t1 - t0)
        val a0 = p0.altitude
        val a1 = p1.altitude
        val altitude = if (a0 != null && a1 != null) a0 + (a1 - a0) * fraction else a0 ?: a1
        return Match(
            fileId = fileId,
            latitude = p0.latitude + (p1.latitude - p0.latitude) * fraction,
            longitude = interpolateLongitude(p0.longitude, p1.longitude, fraction),
            altitude = altitude,
            distance = minOf(t - t0, t1 - t).toLong(),
            interpolated = true,
        )
    }

    /** Between two longitudes the short way round (across ±180°). */
    fun interpolateLongitude(a: Double, b: Double, fraction: Double): Double {
        var delta = b - a
        if (delta > HALF_TURN) delta -= FULL_TURN
        if (delta < -HALF_TURN) delta += FULL_TURN
        var value = a + delta * fraction
        if (value > HALF_TURN) value -= FULL_TURN
        if (value < -HALF_TURN) value += FULL_TURN
        return value
    }

    /**
     * The camera clock offset (seconds) that matches the most photos: whole quarter hours from −14 h to +14 h (time
     * zones), and the one closest to zero among equals. When at least three photos already have a position, those are
     * used (their positions must agree with the track within 1 km); else the photos to be tagged are counted.
     */
    fun suggestedOffset(photos: List<TrackPhoto>, track: GeoTrack, tolerance: Long = DEFAULT_TOLERANCE): Long? {
        if (photos.isEmpty() || track.points.isEmpty()) return null
        val located = photos.filter { it.hasLocation }
        val byId = located.associateBy { it.fileId }
        var best: Pair<Long, Int>? = null
        for (step in -MAX_OFFSET_STEPS..MAX_OFFSET_STEPS) {
            val offset = step * QUARTER_HOUR
            val score = if (located.size >= MIN_LOCATED) {
                match(located, track, offset, tolerance).count { match ->
                    val photo = byId.getValue(match.fileId)
                    distanceMetres(photo.latitude!!, photo.longitude!!, match.latitude, match.longitude) < AGREE_METRES
                }
            } else {
                match(photos, track, offset, tolerance).size
            }
            if (score > 0 && better(offset, score, best)) best = offset to score
        }
        return best?.first
    }

    /** More photos, or as many with a smaller correction. */
    private fun better(offset: Long, score: Int, best: Pair<Long, Int>?): Boolean {
        val (bestOffset, bestScore) = best ?: return true
        return score > bestScore || (score == bestScore && abs(offset) < abs(bestOffset))
    }

    private fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        GeoCoordinate(lat1, lon1).distance(GeoCoordinate(lat2, lon2))

    private const val MILLIS = 1000L
    private const val HALF_TURN = 180.0
    private const val FULL_TURN = 360.0
    private const val MIN_LOCATED = 3
    private const val AGREE_METRES = 1000.0
}
