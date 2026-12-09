/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import com.nextcloud.photos.core.domain.timeline.Capture
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class DateAdjustmentTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    /** 14 June 2024 09:12 on the camera's clock, read as UTC. */
    private val wall = LocalDateTime.of(2024, 6, 14, 9, 12).toEpochSecond(ZoneOffset.UTC)

    /** A photo with offset +02:00 on Nextcloud 33: the server read the wall-clock time as UTC. */
    private val withOffset = PhotoCapture(1, serverTime = wall, localTime = wall, offset = TWO_HOURS)

    /** A photo without offset: the wall-clock time counts in the device's zone. */
    private val withoutOffset = PhotoCapture(2, serverTime = wall, localTime = wall, offset = null)

    @Test
    fun nothingToDo() {
        assertTrue(DateAdjustment().isEmpty)
        assertNull(DateAdjustment().edit(withOffset, berlin))
    }

    @Test
    fun shiftMovesServerAndShownTimeAlike() {
        val edit = DateAdjustment(shift = HOUR).edit(withOffset, berlin)!!

        assertEquals(wall + HOUR, edit.serverTime)
        assertEquals(wall - TWO_HOURS + HOUR, edit.captureTime)
        assertEquals(TWO_HOURS, edit.captureOffset)
        assertEquals(wall + HOUR, edit.localTime)
    }

    @Test
    fun shiftKeepsAPhotoWithoutOffsetInTheDeviceZone() {
        val edit = DateAdjustment(shift = -DAY).edit(withoutOffset, berlin)!!

        assertEquals(wall - DAY, edit.serverTime)
        assertNull(edit.captureOffset)
        // 09:12 in Berlin (summer time, UTC+2), a day earlier.
        assertEquals(wall - TWO_HOURS - DAY, edit.captureTime)
        assertEquals(wall - DAY, edit.localTime)
    }

    @Test
    fun anotherZoneKeepsTheWallClock() {
        // Taken in Tokyo with the camera on home time: still 09:12, but in Tokyo (UTC+9).
        val edit = DateAdjustment(zone = tokyo).edit(withoutOffset, berlin)!!

        assertEquals(wall - NINE_HOURS, edit.captureTime)
        assertEquals(wall - NINE_HOURS, edit.serverTime)
        assertEquals(NINE_HOURS, edit.captureOffset)
        assertEquals(wall, edit.localTime)
    }

    @Test
    fun anotherZoneUsesItsOffsetOnThatDay() {
        val winter = LocalDateTime.of(2024, 1, 10, 12, 0).toEpochSecond(ZoneOffset.UTC)
        val photo = PhotoCapture(3, winter, winter, offset = 0)

        val edit = DateAdjustment(zone = berlin).edit(photo, ZoneOffset.UTC)!!

        assertEquals(HOUR.toInt(), edit.captureOffset)
        assertEquals(winter - HOUR, edit.captureTime)
    }

    @Test
    fun settingTheFirstPhotoShiftsByTheDifference() {
        val target = LocalDateTime.of(2024, 6, 15, 10, 0)

        val adjustment = DateAdjustment.settingFirst(withOffset, target, berlin)

        assertEquals(target.toEpochSecond(ZoneOffset.UTC) - wall, adjustment.shift)
        assertEquals(target.toEpochSecond(ZoneOffset.UTC), adjustment.edit(withOffset, berlin)!!.localTime)
    }

    @Test
    fun settingTheFirstPhotoAfterAZoneChange() {
        val target = LocalDateTime.of(2024, 6, 14, 10, 0)

        val adjustment = DateAdjustment.settingFirst(withoutOffset, target, berlin, tokyo)
        val edit = adjustment.edit(withoutOffset, berlin)!!

        assertEquals(target.toEpochSecond(ZoneOffset.UTC), edit.localTime)
        assertEquals(NINE_HOURS, edit.captureOffset)
    }

    @Test
    fun theIndexShowsTheNewCaptureAgain() {
        listOf(
            DateAdjustment(shift = HOUR),
            DateAdjustment(shift = -DAY),
            DateAdjustment(zone = tokyo),
            DateAdjustment(shift = HOUR, zone = berlin),
        ).forEach { adjustment ->
            listOf(withOffset, withoutOffset, PhotoCapture(4, wall, null, null)).forEach { photo ->
                val edit = adjustment.edit(photo, berlin)!!
                val capture = Capture(edit.captureTime!!, edit.captureOffset)
                val local = localTimeFor(edit.serverTime!!, capture)
                assertEquals(
                    "$adjustment on $photo",
                    capture,
                    CaptureTime.resolve(edit.serverTime!!, local, edit.captureOffset, berlin),
                )
            }
        }
    }

    @Test
    fun undoPutsBackDateAndPlace() {
        val item = item(latitude = 38.7, longitude = -9.1)
        val edit = DateAdjustment(shift = HOUR).edit(withOffset, berlin)!!.copy(latitude = 1.0, longitude = 2.0)

        val undo = MetadataUndo.inverse(edit, item, withOffset, berlin)

        assertEquals(wall, undo.serverTime)
        assertEquals(wall - TWO_HOURS, undo.captureTime)
        assertEquals(TWO_HOURS, undo.captureOffset)
        assertEquals(38.7, undo.latitude!!, 0.0)
        assertEquals(-9.1, undo.longitude!!, 0.0)
    }

    @Test
    fun undoOfANewPlaceRemovesIt() {
        val edit = com.nextcloud.photos.core.model.MetadataEdit(1, latitude = 1.0, longitude = 2.0)

        val undo = MetadataUndo.inverse(edit, item(), null, berlin)

        assertTrue(undo.removeLocation)
        assertNull(undo.serverTime)
    }

    private fun item(latitude: Double? = null, longitude: Double? = null) = MediaItem(
        fileId = 1, path = "/Photos/a.jpg", name = "a.jpg", mimeType = "image/jpeg", kind = MediaKind.IMAGE,
        size = 1, etag = "e", modifiedTime = wall, uploadTime = null, captureTime = wall, width = null, height = null,
        latitude = latitude, longitude = longitude, place = null, placeCountry = null, favorite = false,
        permissions = "RGDNVW", mountType = null, ownerId = "alice", hasPreview = true, blurHash = null,
        livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    private companion object {
        const val HOUR = 3_600L
        const val DAY = 86_400L
        const val TWO_HOURS = 7_200
        const val NINE_HOURS = 32_400
    }
}
