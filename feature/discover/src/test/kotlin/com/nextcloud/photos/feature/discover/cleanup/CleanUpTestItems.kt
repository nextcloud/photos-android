/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind

/** A file of the index for Clean up's tests. */
internal fun item(
    id: Long,
    path: String,
    size: Long = 1000,
    mime: String = "image/jpeg",
    favorite: Boolean = false,
    permissions: String = "RGDNVW",
    mountType: String = "",
) = MediaItem(
    fileId = id,
    path = path,
    name = path.substringAfterLast('/'),
    mimeType = mime,
    kind = if (mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE,
    size = size,
    etag = "e$id",
    modifiedTime = 0,
    uploadTime = null,
    captureTime = 0,
    width = 4000,
    height = 3000,
    latitude = null,
    longitude = null,
    place = null,
    placeCountry = null,
    favorite = favorite,
    permissions = permissions,
    mountType = mountType,
    ownerId = null,
    hasPreview = true,
    blurHash = null,
    livePhotoPeer = null,
    isLivePhotoVideo = false,
    caption = null,
)
