/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.index

import com.nextcloud.android.lib.resources.photos.model.PhotoEntry

private const val DEFAULT_MIME = "application/octet-stream"

/** A photo or video as android-library read it (timeline SEARCH, folder PROPFIND, tag REPORT). */
internal fun PhotoEntry.toRemotePhoto() = RemotePhoto(
    fileId = fileId,
    path = remotePath,
    name = name,
    mimeType = mimeType ?: DEFAULT_MIME,
    size = size ?: 0,
    etag = etag.orEmpty(),
    modifiedTime = lastModified ?: originalDateTime ?: 0,
    uploadTime = uploadTime,
    originalDateTime = originalDateTime,
    width = width,
    height = height,
    latitude = latitude,
    longitude = longitude,
    place = place,
    placeCountry = placeCountry,
    favorite = favorite == true,
    permissions = permissions,
    mountType = mountType?.takeIf { it.isNotEmpty() },
    ownerId = ownerId,
    hasPreview = hasPreview != false,
    hidden = hidden == true,
    blurHash = blurhash,
    livePhotoPeer = livePhotoPeerFileId,
    caption = caption,
)
