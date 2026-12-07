/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.ZoneOffset

/** Device photos that are not backed up yet in the timeline (SPEC §7.18.7, TL-8A). */
class DeviceTimelineTest {
    private val zone = ZoneOffset.UTC

    @Test
    fun devicePhotosAreMergedByCaptureTime() {
        val server = listOf(server(1, T + 300), server(2, T + 100))
        val device = listOf(device(10, T + 200), device(11, T + 400, state = BackupState.FAILED))

        val merged = DeviceTimeline.merge(server, device, TimelineFilter.ALL, zone)

        assertEquals(
            listOf(DeviceMediaIds.of(11), 1L, DeviceMediaIds.of(10), 2L),
            merged.map { it.fileId },
        )
        assertEquals(DeviceBackup.FAILED, merged[0].device)
        assertEquals(DeviceBackup.NOT_BACKED_UP, merged[2].device)
        assertEquals(null, merged[1].device)
    }

    @Test
    fun whatIsOnTheServerOrLeftOutDoesNotShow() {
        val server = listOf(server(1, T))
        val device = listOf(
            device(10, T + 10, state = BackupState.UPLOADED),
            device(11, T + 20, state = BackupState.MATCHED),
            device(12, T + 30, state = BackupState.SKIPPED),
            device(13, T + 40, present = false),
        )

        assertSame(server, DeviceTimeline.merge(server, device, TimelineFilter.ALL, zone))
    }

    @Test
    fun anUncheckedPhotoWithAServerTwinIsLeftOutUntilTheBackupLookedAtIt() {
        val server = listOf(server(1, T))
        // Same second (MediaStore and the server may differ by one) and kind: most likely the same photo.
        val pending = device(10, T + 1, state = BackupState.PENDING)
        val video = device(11, T, state = BackupState.PENDING, video = true)

        val merged = DeviceTimeline.merge(server, listOf(pending, video), TimelineFilter.ALL, zone)
        assertEquals(listOf(1L, DeviceMediaIds.of(11)), merged.map { it.fileId })

        // Duplicate protection did not find it on the server: it shows.
        val queued = pending.copy(state = BackupState.QUEUED)
        assertEquals(2, DeviceTimeline.merge(server, listOf(queued), TimelineFilter.ALL, zone).size)
    }

    @Test
    fun filtersShowTheirKind() {
        val device = listOf(device(10, T), device(11, T + 1, video = true))

        assertEquals(
            listOf(DeviceMediaIds.of(10)),
            DeviceTimeline.merge(emptyList(), device, TimelineFilter.PHOTOS, zone).map { it.fileId },
        )
        assertEquals(
            listOf(DeviceMediaIds.of(11)),
            DeviceTimeline.merge(emptyList(), device, TimelineFilter.VIDEOS, zone).map { it.fileId },
        )
        assertEquals(
            emptyList<TimelineEntry>(),
            DeviceTimeline.merge(emptyList(), device, TimelineFilter.FAVORITES, zone),
        )
    }

    @Test
    fun theEntryCarriesWhatTheTileNeeds() {
        val entry = DeviceTimeline.entry(device(10, T, video = true, state = BackupState.UPLOADING))

        assertEquals(MediaKind.VIDEO, entry.kind)
        assertEquals(T, entry.captureTime)
        assertEquals(DeviceBackup.UPLOADING, entry.device)
        // Without DATE_TAKEN the modification time dates it.
        assertEquals(T + 5, DeviceTimeline.captureTime(device(11, T).copy(dateTaken = null, dateModified = T + 5)))
    }

    private fun server(id: Long, time: Long) = TimelineEntry(
        fileId = id,
        captureTime = time,
        kind = MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e$id",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
    )

    private fun device(
        id: Long,
        time: Long,
        state: BackupState = BackupState.QUEUED,
        video: Boolean = false,
        present: Boolean = true,
    ) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_$id.jpg",
        mimeType = if (video) "video/mp4" else "image/jpeg",
        video = video,
        size = 1,
        dateTaken = time * 1000,
        dateModified = time,
        dateAdded = time,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = state,
        remotePath = null,
        present = present,
        firstSeen = 0,
        updatedAt = 0,
    )

    private companion object {
        const val T = 1_780_000_000L
    }
}
