/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** One tile of the timeline grid: what a tile needs, without the full [MediaItem]. */
data class TimelineEntry(
    val fileId: Long,
    val captureTime: Long,
    val kind: MediaKind,
    val mimeType: String,
    val etag: String,
    val width: Int?,
    val height: Int?,
    val favorite: Boolean,
    val isLivePhoto: Boolean,
    val blurHash: String?,
    /** Below the user's files root; stacks group by folder and shot name (TL-6). */
    val path: String = "",
    /** Other copies of the same shot shown under this one (TL-6); empty when the entry is not a stack. */
    val stackMembers: List<Long> = emptyList(),
    /** The server has a preview of it; a photo without one is never a key photo while there is another (§6.4). */
    val hasPreview: Boolean = true,
    /** Duration of a video once read from its header; null while unknown (§6.4). */
    val durationMs: Long? = null,
    /** An Android motion photo: a JPEG with an embedded video, once its header was read (§5.4). */
    val isMotionPhoto: Boolean = false,
    /**
     * UTC offset of the place the shot was taken, in seconds, when the camera wrote one (EXIF `OffsetTimeOriginal`,
     * TL-2): its day is then the date there. Null: this device's time zone.
     */
    val captureOffset: Int? = null,
    /** A copy is on the device for offline use (SPEC §7.19): the tile shows the "available offline" badge. */
    val availableOffline: Boolean = false,
    /** The user made this file available offline ("Remove from offline" applies to it, SPEC §7.19). */
    val offlinePinned: Boolean = false,
    /**
     * A photo or video on this device that is not backed up yet (SPEC §7.18.7, TL-8A): it has no server file, its
     * [fileId] is a [DeviceMediaIds] id. Null for the server's files.
     */
    val device: DeviceBackup? = null,
    /** In a partner's folder (SH-8): the partner's name; the tile shows the partner badge. */
    val partner: String? = null,
) {
    /** On this device only, not on the server (SPEC §7.18.7). */
    val isOnDevice: Boolean get() = device != null

    /** This entry and the copies stacked under it. */
    val allFileIds: List<Long> get() = listOf(fileId) + stackMembers

    /** In the user's own files; false for others' photos in a shared album, which can only be viewed (SH-3). */
    val isInOwnFiles: Boolean get() = MediaPaths.isInOwnFiles(path)
}
