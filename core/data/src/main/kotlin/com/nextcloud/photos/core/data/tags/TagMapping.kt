/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagItemEntity
import com.nextcloud.photos.core.database.library.TagRow
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TagCover
import com.nextcloud.photos.core.network.index.RemotePhoto
import com.nextcloud.photos.core.network.tags.RemoteTag

internal fun TagRow.toTag() = tag.toTag(count = tag.count ?: memberCount, cover = coverEtag)

internal fun TagEntity.toTag(count: Int = this.count ?: 0, cover: String? = null) = Tag(
    id = id,
    name = name,
    userVisible = userVisible,
    userAssignable = userAssignable,
    canAssign = canAssign,
    color = color,
    count = count,
    cover = coverFileId?.let { TagCover(it, cover.orEmpty()) },
)

/**
 * The row of a tag just read; what the server did not say this time ([RemoteTag.count] is only in the listing of tags
 * in use) and the bookkeeping of its files stay as they were.
 */
internal fun RemoteTag.toEntity(previous: TagEntity?, withCount: Boolean) = TagEntity(
    id = id,
    name = name,
    userVisible = userVisible,
    userAssignable = userAssignable,
    canAssign = canAssign,
    color = color,
    count = if (withCount) count else previous?.count,
    coverFileId = if (withCount) coverFileId else previous?.coverFileId,
    membersCount = previous?.membersCount ?: UNKNOWN,
    membersReadAt = previous?.membersReadAt,
    contentFetchedAt = previous?.contentFetchedAt,
)

/** A tag first met in a change made on this device (created, or given before any listing). */
internal fun Tag.toEntity() = TagEntity(
    id = id,
    name = name,
    userVisible = userVisible,
    userAssignable = userAssignable,
    canAssign = canAssign,
    color = color,
    count = null,
    coverFileId = null,
)

internal fun RemoteTag.toTag() = Tag(
    id = id,
    name = name,
    userVisible = userVisible,
    userAssignable = userAssignable,
    canAssign = canAssign,
    color = color,
    count = count ?: 0,
)

internal const val UNKNOWN = -1

internal fun RemotePhoto.toTagItem(tagId: Long): TagItemEntity {
    val kind = if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
    return TagItemEntity(
        tagId = tagId,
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

/** A file only known from a tag's photos (outside the timeline folders), for the viewer, share and save. */
fun TagItemEntity.toMediaItem() = MediaItem(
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
