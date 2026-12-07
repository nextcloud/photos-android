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
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.network.RemoteAlbumItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private fun kindOf(mimeType: String) = if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE

/**
 * The row of a file the album lists. A file the user does not own has no path in the user's files: in a shared album
 * (SH-3) [othersPath] gives its path in the album, elsewhere it is left out (null).
 */
internal fun RemoteAlbumItem.toEntity(
    albumId: Long,
    othersPath: ((RemoteAlbumItem) -> String)? = null,
): AlbumItemEntity? {
    val path = ownerPath ?: othersPath?.invoke(this) ?: return null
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

/** `nc:collaborators` as stored in the album row (the server's JSON shape, SH-1, SH-2). */
@Serializable
private data class StoredCollaborator(val id: String, val label: String = "", val type: Int)

private val collaboratorsJson = Json { ignoreUnknownKeys = true }
private val collaboratorsSerializer = ListSerializer(StoredCollaborator.serializer())
private const val TYPE_USER = 0
private const val TYPE_GROUP = 1
private const val TYPE_LINK = 3

internal fun encodeCollaborators(collaborators: List<AlbumCollaborator>): String = if (collaborators.isEmpty()) {
    ""
} else {
    val stored = collaborators.map {
        val type = when (it.type) {
            AlbumCollaborator.Type.USER -> TYPE_USER
            AlbumCollaborator.Type.GROUP -> TYPE_GROUP
            AlbumCollaborator.Type.LINK -> TYPE_LINK
        }
        StoredCollaborator(it.id, it.label, type)
    }
    collaboratorsJson.encodeToString(collaboratorsSerializer, stored)
}

internal fun decodeCollaborators(text: String): List<AlbumCollaborator> = if (text.isEmpty()) {
    emptyList()
} else {
    try {
        collaboratorsJson.decodeFromString(collaboratorsSerializer, text).mapNotNull {
            val type = when (it.type) {
                TYPE_USER -> AlbumCollaborator.Type.USER
                TYPE_GROUP -> AlbumCollaborator.Type.GROUP
                TYPE_LINK -> AlbumCollaborator.Type.LINK
                else -> return@mapNotNull null
            }
            AlbumCollaborator(it.id, it.label, type)
        }
    } catch (_: SerializationException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}
