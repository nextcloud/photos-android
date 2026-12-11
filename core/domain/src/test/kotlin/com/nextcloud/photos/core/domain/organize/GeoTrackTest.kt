/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs

/** GPX and KML, matching by time, the camera clock (photos-apple `GeoTrackTests`). */
class GeoTrackTest {
    private fun day(year: Int, month: Int, day: Int, hour: Int = 0) =
        LocalDateTime.of(year, month, day, hour, 0).toEpochSecond(ZoneOffset.UTC)

    private fun photo(id: Long, time: Long, latitude: Double? = null, longitude: Double? = null) =
        TrackPhoto(id, time, latitude, longitude)

    @Test
    fun readsGpx() {
        val track = GeoTrack.parse(GPX.toByteArray())
        assertEquals(3, track.points.size)
        assertEquals("Morning walk", track.name)
        assertEquals(500.0, track.points[0].altitude!!, 0.0)
        assertEquals(day(2024, 6, 14, 10) * 1000 + 500, track.end)
    }

    @Test
    fun readsKml() {
        val track = GeoTrack.parse(KML.toByteArray())
        assertEquals(3, track.points.size)
        // Sorted by time: 07:10Z (the +02:00 one) first.
        assertEquals((day(2024, 6, 14, 7) + 600) * 1000, track.points[0].time)
        assertEquals(11.2, track.points[0].longitude, 0.0)
        assertEquals(41.9, track.points[2].latitude, 0.0)
        assertEquals("Day", track.name)
    }

    @Test
    fun refusesFilesWithoutTimes() {
        val noTimes = assertThrows(GeoTrack.ParseException::class.java) {
            GeoTrack.parse("<gpx><wpt lat=\"1\" lon=\"2\"/></gpx>".toByteArray())
        }
        assertEquals(GeoTrack.ParseException.Reason.NO_TIMED_POINTS, noTimes.reason)
        val notXml = assertThrows(GeoTrack.ParseException::class.java) { GeoTrack.parse("not xml".toByteArray()) }
        assertEquals(GeoTrack.ParseException.Reason.UNREADABLE, notXml.reason)
    }

    @Test
    fun severalFilesAreOneTrack() {
        val merged = GeoTrack.merged(listOf(GeoTrack.parse(KML.toByteArray()), GeoTrack.parse(GPX.toByteArray())))
        assertEquals(6, merged.points.size)
        assertEquals("Day", merged.name)
        assertEquals(merged.points.sortedBy { it.time }, merged.points)
    }

    @Test
    fun matchesByTime() {
        val track = GeoTrack.parse(GPX.toByteArray())
        val photos = listOf(
            // Between the first two: interpolated.
            photo(1, day(2024, 6, 14, 9) + 300),
            // 10 min after point 2, the next 50 min later: not interpolated, outside the tolerance.
            photo(2, day(2024, 6, 14, 9) + 1200),
            // An hour after the end.
            photo(3, day(2024, 6, 14, 11)),
            // 3 minutes before the start.
            photo(4, day(2024, 6, 14, 8) + 3420),
        )
        val matches = GeoTagger.match(photos, track, tolerance = 5 * 60).associateBy { it.fileId }
        val first = matches.getValue(1)
        assertTrue(first.interpolated)
        assertTrue(abs(first.latitude - 48.05) < 0.0001)
        assertTrue(abs(first.longitude - 11.1) < 0.0001)
        assertEquals(510.0, first.altitude!!, 0.0001)
        assertNull(matches[2])
        assertNull(matches[3])
        assertEquals(48.0, matches.getValue(4).latitude, 0.0)
        assertFalse(matches.getValue(4).interpolated)
        // With a 15 minute tolerance the second photo takes the nearer point.
        assertEquals(48.1, GeoTagger.match(listOf(photos[1]), track, tolerance = 15 * 60).first().latitude, 0.0)
    }

    @Test
    fun correctsTheCameraClock() {
        val track = GeoTrack.parse(GPX.toByteArray())
        // The camera was set to UTC+2 and the server read its times as UTC: two hours late.
        val photos = listOf(photo(1, day(2024, 6, 14, 11) + 300), photo(2, day(2024, 6, 14, 11) + 400))
        assertTrue(GeoTagger.match(photos, track).isEmpty())
        val offset = GeoTagger.suggestedOffset(photos, track)
        assertEquals(-7200L, offset)
        assertEquals(2, GeoTagger.match(photos, track, offset = offset!!).size)
        // Three photos with positions: the offset where they agree with the track wins.
        val located = listOf(
            photo(5, day(2024, 6, 14, 11), 48.0, 11.0),
            photo(6, day(2024, 6, 14, 11) + 600, 48.1, 11.2),
            photo(7, day(2024, 6, 14, 12), 48.2, 11.4),
        )
        assertEquals(-7200L, GeoTagger.suggestedOffset(located, track))
        assertNull(GeoTagger.suggestedOffset(emptyList(), track))
        assertNotNull(GeoTagger.suggestedOffset(photos, GeoTrack.parse(KML.toByteArray())))
    }

    @Test
    fun interpolatesAcrossTheDateLine() {
        val middle = GeoTagger.interpolateLongitude(179.0, -179.0, 0.5)
        assertTrue(abs(middle - 180) < 0.0001 || abs(middle + 180) < 0.0001)
        assertEquals(175.0, GeoTagger.interpolateLongitude(170.0, -170.0, 0.25), 0.0001)
    }

    @Test
    fun timesWithAndWithoutZoneOrFraction() {
        assertEquals(day(2024, 6, 14, 9) * 1000, GeoTrack.time("2024-06-14T09:00:00Z"))
        assertEquals(day(2024, 6, 14, 7) * 1000, GeoTrack.time(" 2024-06-14T09:00:00+02:00 "))
        assertEquals(day(2024, 6, 14, 9) * 1000 + 250, GeoTrack.time("2024-06-14T09:00:00.250"))
        assertNull(GeoTrack.time("yesterday"))
    }

    private companion object {
        val GPX = """
            <?xml version="1.0"?>
            <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><name>Morning walk</name></metadata>
              <trk><name>Track</name><trkseg>
                <trkpt lat="48.0" lon="11.0"><ele>500</ele><time>2024-06-14T09:00:00Z</time></trkpt>
                <trkpt lat="48.1" lon="11.2"><ele>520</ele><time>2024-06-14T09:10:00Z</time></trkpt>
                <trkpt lat="48.2" lon="11.4"><time>2024-06-14T10:00:00.500Z</time></trkpt>
                <trkpt lat="1" lon="2"></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val KML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2">
            <Document><name>Day</name>
              <Placemark><gx:Track>
                <when>2024-06-14T09:00:00Z</when><when>2024-06-14T09:10:00+02:00</when>
                <gx:coord>11.0 48.0 500</gx:coord><gx:coord>11.2 48.1 520</gx:coord>
              </gx:Track></Placemark>
              <Placemark><TimeStamp><when>2024-06-14T12:00:00Z</when></TimeStamp><Point><coordinates>12.5,41.9,20</coordinates></Point></Placemark>
            </Document></kml>
        """.trimIndent()
    }
}
