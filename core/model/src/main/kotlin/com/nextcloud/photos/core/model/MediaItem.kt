/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** Image or video. */
enum class MediaKind { IMAGE, VIDEO }

/**
 * One photo or video of the library index (SPEC §5.3, as iOS §5.4.1). Times are epoch seconds (UTC).
 *
 * @param path path below the user's files root, for example "/Photos/2026/IMG_0001.jpg"
 * @param captureTime `nc:metadata-photos-original_date_time`, falling back to the modification time
 * @param livePhotoPeer file id of the other half of an iOS Live Photo
 * @param isLivePhotoVideo the hidden video half of a Live Photo; never shown as its own item
 */
data class MediaItem(
    val fileId: Long,
    val path: String,
    val name: String,
    val mimeType: String,
    val kind: MediaKind,
    val size: Long,
    val etag: String,
    val modifiedTime: Long,
    val uploadTime: Long?,
    val captureTime: Long,
    val width: Int?,
    val height: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    val placeCountry: String?,
    val favorite: Boolean,
    val permissions: String?,
    val mountType: String?,
    val ownerId: String?,
    val hasPreview: Boolean,
    val blurHash: String?,
    val livePhotoPeer: Long?,
    val isLivePhotoVideo: Boolean,
    val caption: String?,
) {
    val isLivePhoto: Boolean get() = livePhotoPeer != null && !isLivePhotoVideo
}

/** The timeline filters (TL-1). */
enum class TimelineFilter { ALL, PHOTOS, VIDEOS, FAVORITES }
