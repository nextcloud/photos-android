/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.feature.organize.MetadataEditFixtures.state
import com.nextcloud.photos.feature.organize.MetadataEditFixtures.wall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class MetadataEditUiStateTest {
    @Test
    fun renameNamesFollowThePatternAndSkipWhatCantBeRenamed() {
        val bobs = state.photos.last().let { it.copy(item = it.item.copy(permissions = "RGD")) }
        val renaming = state.copy(
            mode = MetadataEditMode.RENAME,
            photos = state.photos.dropLast(1) + bobs,
            rename = RenameForm("Trip {counter:2}", start = 7),
            existingNames = mapOf("/Photos" to setOf("Trip 08.jpg")),
        )

        assertEquals(1, renaming.skipped)
        // Oldest first (photo 3, 10:12 in Berlin, was taken with photo 1); "Trip 08.jpg" belongs to another file.
        assertEquals(mapOf(1L to "Trip 07.jpg", 2L to "Trip 09.jpg", 3L to "Trip 08 (2).jpg"), renaming.newNames)
        assertTrue(renaming.hasChanges)
        assertTrue(renaming.edits.isEmpty())
        // Names that stay are no change.
        assertFalse(renaming.copy(rename = RenameForm("{name}")).hasChanges)
        assertEquals("Trip {date}", withToken("Trip", "{date}"))
        assertEquals("{date}", withToken("", "{date}"))
    }

    @Test
    fun theTrackPlacesTheEditablePhotosTakenWhileItWasRecorded() {
        val tracking = state.copy(mode = MetadataEditMode.TRACK, track = TrackForm(MetadataEditFixtures.track))

        // Photo 1 has a location already; 2 (08:24 UTC) and 3 (10:12 in Berlin, 08:12 UTC) lie between two points of
        // the track; 4 is Bob's.
        assertEquals(listOf(2L, 3L), tracking.trackPool.map { it.item.fileId })
        val edits = tracking.edits.associateBy { it.fileId }
        assertEquals(setOf(2L, 3L), edits.keys)
        assertEquals(38.724, edits.getValue(2).latitude!!, 0.0001)
        assertEquals(38.712, edits.getValue(3).latitude!!, 0.0001)
        // All photos: photo 1 (08:12 UTC) too; a clock an hour off puts them all off the track.
        val all = tracking.copy(track = tracking.track.copy(onlyMissing = false))
        assertEquals(setOf(1L, 2L, 3L), all.edits.map { it.fileId }.toSet())
        assertTrue(all.copy(track = all.track.copy(offsetMinutes = 60)).edits.isEmpty())
        assertTrue(tracking.copy(track = TrackForm()).edits.isEmpty())
    }

    @Test
    fun nothingChangesUntilTheFormDoes() {
        assertTrue(state.edits.isEmpty())
        assertEquals(1, state.skipped)
    }

    @Test
    fun aShiftChangesTheUsersOwnPhotosOnly() {
        val edits = state.copy(date = DateForm(hours = 1, minutes = -30)).edits

        assertEquals(listOf(1L, 2L, 3L), edits.map { it.fileId })
        assertEquals(wall + HALF_HOUR, edits.first().serverTime)
    }

    @Test
    fun settingTheFirstPhotoKeepsTheIntervals() {
        val target = LocalDateTime.of(2024, 6, 15, 10, 0)
        val edits = state.copy(date = DateForm(setFirst = true, first = target)).edits

        assertEquals(target.toEpochSecond(ZoneOffset.UTC), edits[0].localTime)
        assertEquals(edits[0].localTime!! + MINUTES_12, edits[1].localTime)
    }

    @Test
    fun theZoneComesWithTheShift() {
        val edits = state.copy(date = DateForm(zone = "Asia/Tokyo")).edits

        assertTrue(edits.all { it.captureOffset == NINE_HOURS })
        // The wall-clock time stays.
        assertEquals(wall, edits[0].localTime)
    }

    @Test
    fun placeEditsFollowTheSwitches() {
        val place = state.copy(mode = MetadataEditMode.PLACE)
        assertTrue(place.edits.isEmpty())

        val set = place.copy(place = PlaceForm(latitude = 1.0, longitude = 2.0))
        assertEquals(3, set.edits.size)

        val missing = set.copy(place = set.place.copy(onlyMissing = true))
        assertEquals(listOf(2L, 3L), missing.edits.map { it.fileId })

        val remove = place.copy(place = PlaceForm(remove = true))
        assertEquals(listOf(1L), remove.edits.map { it.fileId })
        assertTrue(remove.edits.single().removeLocation)
    }

    @Test
    fun previewShowsBeforeAndAfter() {
        val photo = state.photos.first()
        assertNull(state.preview(photo).second)

        val (before, after) = state.copy(date = DateForm(days = 1)).preview(photo)
        assertEquals(before.instant + DAY, after!!.instant)
        assertEquals(before.offset, after.offset)
    }

    @Test
    fun coordinatesAreReadAndWritten() {
        assertEquals(LatLng(38.7174, -9.1331), Coordinates.parse("38.7174, -9.1331"))
        assertEquals(LatLng(38.7174, -9.1331), Coordinates.parse(" 38.7174 -9.1331 "))
        assertNull(Coordinates.parse("91, 0"))
        assertNull(Coordinates.parse("Lisbon"))
        assertEquals("38.71740, -9.13310", Coordinates.format(38.7174, -9.1331))
    }

    @Test
    fun zonesHaveCityAndOffset() {
        val name = TimeZones.name("America/St_Johns", java.time.Instant.parse("2024-01-10T12:00:00Z"))
        assertEquals("St Johns (UTC-3:30)", name)
        assertTrue(TimeZones.search("tokyo").contains("Asia/Tokyo"))
    }

    private companion object {
        const val HALF_HOUR = 1_800L
        const val MINUTES_12 = 720L
        const val DAY = 86_400L
        const val NINE_HOURS = 32_400
    }
}
