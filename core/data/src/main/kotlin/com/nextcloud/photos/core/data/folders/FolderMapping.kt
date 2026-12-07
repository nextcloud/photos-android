/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.folders

import com.nextcloud.photos.core.database.library.FolderEntity
import com.nextcloud.photos.core.database.library.FolderItemEntity
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.network.folders.RemoteFolder
import com.nextcloud.photos.core.network.folders.RemotePreview
import com.nextcloud.photos.core.network.index.RemotePhoto

private const val PREVIEW_SEPARATOR = ","
private const val ETAG_SEPARATOR = ":"

internal fun List<RemotePreview>.encode(): String =
    joinToString(PREVIEW_SEPARATOR) { "${it.fileId}$ETAG_SEPARATOR${it.etag}" }

internal fun decodePreviews(value: String): List<FolderPreview> = value.split(PREVIEW_SEPARATOR).mapNotNull { part ->
    val fileId = part.substringBefore(ETAG_SEPARATOR).toLongOrNull() ?: return@mapNotNull null
    FolderPreview(fileId, part.substringAfter(ETAG_SEPARATOR, ""))
}

internal fun FolderEntity.toFolder() = Folder(
    view = FolderView.valueOf(view),
    path = path,
    name = name,
    fileId = fileId,
    etag = etag,
    mountType = mountType,
    ownerId = ownerId,
    ownerName = ownerName,
    permissions = permissions,
    previews = decodePreviews(previews),
    contentFetched = contentFetchedAt != null,
)

/**
 * The row of a folder just listed in [parent]. The mosaic read before stays while the folder did not change; one the
 * server named replaces it.
 */
internal fun RemoteFolder.toEntity(view: FolderView, parent: String?, previous: FolderEntity?): FolderEntity {
    val path = FolderPaths.normalize(path)
    val unchanged = previous != null && previous.previewsEtag == etag
    return FolderEntity(
        view = view.name,
        path = path,
        parent = parent,
        name = if (path == FolderPaths.ROOT) "" else name.ifEmpty { FolderPaths.name(path) },
        fileId = fileId,
        etag = etag,
        mountType = mountType,
        ownerId = ownerId,
        ownerName = ownerName,
        permissions = permissions,
        previews = when {
            previews.isNotEmpty() -> previews.encode()
            unchanged -> previous.previews
            else -> previous?.previews.orEmpty()
        },
        previewsEtag = when {
            previews.isNotEmpty() -> etag

            unchanged -> previous.previewsEtag

            // Shown until read again for the new ETag.
            else -> null
        },
        contentFetchedAt = previous?.contentFetchedAt,
    )
}

internal fun RemotePhoto.toFolderItem(folder: String): FolderItemEntity {
    val kind = if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
    return FolderItemEntity(
        folder = folder,
        fileId = fileId,
        path = path,
        name = name,
        mimeType = mimeType,
        kind = kind.name,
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
        isLivePhotoVideo = hidden && kind == MediaKind.VIDEO,
        caption = caption,
    )
}

/** A file only known from a folder (outside the timeline folders), for the viewer, share and save. */
fun FolderItemEntity.toMediaItem() = MediaItem(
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
