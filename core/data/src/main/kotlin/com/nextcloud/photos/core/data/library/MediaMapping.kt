/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.network.index.RemotePhoto

internal fun RemotePhoto.toEntity(root: String, generation: Long) = MediaEntity(
    fileId = fileId,
    path = path,
    name = name,
    mimeType = mimeType,
    kind = (if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE).name,
    size = size,
    etag = etag,
    modifiedTime = modifiedTime,
    uploadTime = uploadTime,
    // TL-2: capture time, falling back to the modification time
    captureTime = originalDateTime?.takeIf { it > 0 } ?: modifiedTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = place,
    placeCountry = placeCountry,
    favorite = favorite,
    permissions = permissions,
    mountType = mountType,
    ownerId = ownerId,
    hasPreview = hasPreview,
    blurHash = blurHash,
    livePhotoPeer = livePhotoPeer,
    isLivePhotoVideo = hidden && mimeType.startsWith("video/"),
    caption = caption,
    sourceRoot = root,
    syncGeneration = generation,
)

fun MediaEntity.toMediaItem() = MediaItem(
    fileId = fileId,
    path = path,
    name = name,
    mimeType = mimeType,
    kind = MediaKind.valueOf(kind),
    size = size,
    etag = etag,
    modifiedTime = modifiedTime,
    uploadTime = uploadTime,
    captureTime = captureTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = place,
    placeCountry = placeCountry,
    favorite = favorite,
    permissions = permissions,
    mountType = mountType,
    ownerId = ownerId,
    hasPreview = hasPreview,
    blurHash = blurHash,
    livePhotoPeer = livePhotoPeer,
    isLivePhotoVideo = isLivePhotoVideo,
    caption = caption,
)
