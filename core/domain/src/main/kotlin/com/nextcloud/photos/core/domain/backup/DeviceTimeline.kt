/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import java.time.ZoneId

/**
 * The device's photos that are not backed up yet, in the timeline (SPEC §7.18.7, TL-8A, as iOS §21.1.1
 * `DeviceTimeline`): the backup ledger says which they are, and they are merged into the server's timeline by
 * capture time, so sections, the scrubber and the zoom levels just work.
 */
object DeviceTimeline {
    private const val MILLIS = 1_000L

    /** A capture second may differ by this much between MediaStore and the server. */
    private const val SAME_SECOND = 1L

    /** The timeline entry of a ledger row that is not on the server. */
    fun entry(item: BackupLedgerItem): TimelineEntry = TimelineEntry(
        fileId = DeviceMediaIds.of(requireNotNull(item.mediaStoreId)),
        captureTime = captureTime(item),
        kind = if (item.video) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = item.mimeType ?: if (item.video) "video/*" else "image/*",
        etag = "",
        width = null,
        height = null,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        device = badge(item),
    )

    /** When the photo was taken (epoch seconds): MediaStore `DATE_TAKEN`, else the file's modification time. */
    fun captureTime(item: BackupLedgerItem): Long = item.dateTaken?.let { it / MILLIS } ?: item.dateModified

    fun badge(item: BackupLedgerItem): DeviceBackup = when (item.state) {
        BackupState.UPLOADING -> DeviceBackup.UPLOADING
        BackupState.FAILED -> DeviceBackup.FAILED
        else -> DeviceBackup.NOT_BACKED_UP
    }

    /**
     * [server]'s entries with the device photos of [device] that [filter] shows, in timeline order.
     *
     * Only rows that are on the device and not on the server count (uploaded or matched ones show as the server's
     * copy). A row that duplicate protection has not looked at yet (§7.18.4) whose capture second and kind are those of
     * a server photo is left out: most likely it is that photo, uploaded by another app; once the backup checked it
     * and did not find it on the server it always shows.
     */
    fun merge(
        server: List<TimelineEntry>,
        device: List<BackupLedgerItem>,
        filter: TimelineFilter,
        zone: ZoneId,
    ): List<TimelineEntry> {
        val shown = device.filter { it.shows(filter) }
        if (shown.isEmpty()) return server
        val serverShots = HashSet<Pair<Long, MediaKind>>(server.size * 2)
        server.forEach { serverShots += it.captureTime to it.kind }
        val entries = shown.mapNotNull { item ->
            val entry = entry(item)
            val unchecked = item.state == BackupState.PENDING || item.state == BackupState.RECONCILING
            val onServer = unchecked && (-SAME_SECOND..SAME_SECOND).any {
                (entry.captureTime + it to entry.kind) in serverShots
            }
            entry.takeUnless { onServer }
        }
        if (entries.isEmpty()) return server
        return CaptureTime.inTimelineOrder(server + entries, zone)
    }

    private fun BackupLedgerItem.shows(filter: TimelineFilter): Boolean {
        val waiting = present && mediaStoreId != null && !state.isOnServer && state != BackupState.SKIPPED
        return waiting && when (filter) {
            TimelineFilter.ALL -> true

            TimelineFilter.PHOTOS -> !video

            TimelineFilter.VIDEOS -> video

            // A device photo has no Nextcloud favourite.
            TimelineFilter.FAVORITES -> false
        }
    }
}
