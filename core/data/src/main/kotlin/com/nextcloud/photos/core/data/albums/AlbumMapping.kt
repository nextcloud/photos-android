/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import com.nextcloud.photos.core.data.upload.UploadedMedia
import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.network.RemoteAlbumItem

private fun kindOf(mimeType: String) = if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE

/** The row of a file the album lists; null for a file the user does not own (no path in the user's files). */
internal fun RemoteAlbumItem.toEntity(albumId: Long): AlbumItemEntity? {
    val path = ownerPath ?: return null
    val kind = kindOf(mimeType)
    return AlbumItemEntity(
        albumId = albumId,
        fileId = fileId,
        childName = childName,
        origin = origin,
        path = path,
        name = name,
        mimeType = mimeType,
        kind = kind.name,
        size = size,
        etag = etag,
        modifiedTime = modifiedTime,
        // TL-2: capture time, falling back to the modification time
        captureTime = originalDateTime?.takeIf { it > 0 } ?: modifiedTime,
        width = width,
        height = height,
        latitude = latitude,
        longitude = longitude,
        place = place,
        favorite = favorite,
        permissions = permissions,
        hasPreview = hasPreview,
        blurHash = blurHash,
        livePhotoPeer = livePhotoPeer,
        isLivePhotoVideo = hidden && kind == MediaKind.VIDEO,
    )
}

/** A file just uploaded into the album; the album's next refresh fills in what the server knows of it. */
internal fun UploadedMedia.toAlbumItem(albumId: Long) = AlbumItemEntity(
    albumId = albumId,
    fileId = fileId,
    childName = "$fileId-$name",
    origin = AlbumRepository.ORIGIN_USER,
    path = path,
    name = name,
    mimeType = mimeType,
    kind = if (mimeType.startsWith("video/")) MediaKind.VIDEO.name else MediaKind.IMAGE.name,
    size = size,
    etag = etag.orEmpty(),
    modifiedTime = captureTime,
    captureTime = captureTime,
    width = null,
    height = null,
    latitude = null,
    longitude = null,
    place = null,
    favorite = false,
    permissions = null,
    hasPreview = true,
    blurHash = null,
    livePhotoPeer = null,
    isLivePhotoVideo = false,
)

/** An index row as it shows in an album, until the album's content is read; named as the server names children. */
internal fun MediaEntity.toAlbumItem(albumId: Long) = AlbumItemEntity(
    albumId = albumId,
    fileId = fileId,
    childName = "$fileId-$name",
    origin = AlbumRepository.ORIGIN_USER,
    path = path,
    name = name,
    mimeType = mimeType,
    kind = kind,
    size = size,
    etag = etag,
    modifiedTime = modifiedTime,
    captureTime = captureTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = place,
    favorite = favorite,
    permissions = permissions,
    hasPreview = hasPreview,
    blurHash = blurHash,
    livePhotoPeer = livePhotoPeer,
    isLivePhotoVideo = isLivePhotoVideo,
)

/** A file only known from an album (outside the timeline folders), for the viewer, share and save. */
fun AlbumItemEntity.toMediaItem() = MediaItem(
    fileId = fileId,
    path = path,
    name = name,
    mimeType = mimeType,
    kind = MediaKind.valueOf(kind),
    size = size,
    etag = etag,
    modifiedTime = modifiedTime,
    uploadTime = null,
    captureTime = captureTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = place,
    placeCountry = null,
    favorite = favorite,
    permissions = permissions,
    mountType = null,
    ownerId = null,
    hasPreview = hasPreview,
    blurHash = blurHash,
    livePhotoPeer = livePhotoPeer,
    isLivePhotoVideo = isLivePhotoVideo,
    caption = null,
)
