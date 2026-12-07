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
 * @param path path below the user's files root, for example "/Photos/2026/IMG_0001.jpg"; for another user's photo in
 *   an album shared with the user a [MediaPaths.isInOwnFiles] false path below the WebDAV root (SH-3)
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

    /** In the user's own files: false for others' photos in shared albums, which can only be viewed (SH-3). */
    val isInOwnFiles: Boolean get() = MediaPaths.isInOwnFiles(path)
}

/**
 * Paths of photos and videos (SPEC §5.3). Files the user has are addressed below their files root ("/Photos/a.jpg").
 * Another user's photo in an album shared with the user is not in the user's files; it is read through the album
 * (`/remote.php/dav/photos/<user>/sharedalbums/<album>/<child>`, SH-3), and its path is that one below the WebDAV
 * root with [DAV_ROOT] in front.
 */
object MediaPaths {
    const val DAV_ROOT = "dav:"

    fun isInOwnFiles(path: String): Boolean = !path.startsWith(DAV_ROOT)

    /** The path of [child] of the shared album [album] (its name on the server) of [userId]. */
    fun sharedAlbumChild(userId: String, album: String, child: String): String =
        "$DAV_ROOT/photos/$userId/sharedalbums/$album/$child"

    /** Below the WebDAV root ("/photos/…"), for a path that is not [isInOwnFiles]; else null. */
    fun davRootPath(path: String): String? = path.takeIf { !isInOwnFiles(it) }?.removePrefix(DAV_ROOT)
}

/** The timeline filters (TL-1). */
enum class TimelineFilter { ALL, PHOTOS, VIDEOS, FAVORITES }
