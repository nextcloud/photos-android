/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.people

import com.nextcloud.photos.core.database.library.PersonEntity
import com.nextcloud.photos.core.database.library.PersonItemEntity
import com.nextcloud.photos.core.database.library.PersonRow
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.network.people.RemoteFace
import com.nextcloud.photos.core.network.people.RemotePerson

internal fun PersonRow.toPerson() = person.toPerson(coverEtag, coverPhotoWidth, coverPhotoHeight)

internal fun PersonEntity.toPerson(coverEtag: String? = null, coverWidth: Int? = null, coverHeight: Int? = null) =
    Person(
        id = id,
        name = name,
        count = count,
        cover = coverFileId?.let { PersonCover(it, coverEtag.orEmpty(), coverBox(), coverWidth, coverHeight) },
        hidden = hidden,
    )

private fun PersonEntity.coverBox(): FaceBox? {
    val x = coverX ?: return null
    val y = coverY ?: return null
    val size = coverWidth?.let { width -> coverHeight?.let { width to it } } ?: return null
    return FaceBox(x, y, size.first, size.second)
}

/** The person as the server lists it now; [previous] keeps what only this device knows (hidden, photos read). */
internal fun RemotePerson.toEntity(id: Long, previous: PersonEntity?) = PersonEntity(
    id = id,
    name = name,
    count = count,
    coverFileId = coverFileId,
    coverX = coverBox?.x,
    coverY = coverBox?.y,
    coverWidth = coverBox?.width,
    coverHeight = coverBox?.height,
    hidden = previous?.hidden ?: false,
    contentFetchedAt = previous?.contentFetchedAt,
)

internal fun RemoteFace.toItem(personId: Long): PersonItemEntity {
    val kind = if (photo.mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
    return PersonItemEntity(
        personId = personId,
        detectionId = detectionId,
        childName = childName,
        faceX = box?.x,
        faceY = box?.y,
        faceWidth = box?.width,
        faceHeight = box?.height,
        fileId = photo.fileId,
        path = photo.path,
        name = photo.name,
        mimeType = photo.mimeType,
        kind = kind.name,
        size = photo.size,
        etag = photo.etag,
        modifiedTime = photo.modifiedTime,
        uploadTime = photo.uploadTime,
        // TL-2: capture time, falling back to the modification time
        captureTime = photo.originalDateTime?.takeIf { it > 0 } ?: photo.modifiedTime,
        width = photo.width,
        height = photo.height,
        latitude = photo.latitude,
        longitude = photo.longitude,
        place = photo.place,
        placeCountry = photo.placeCountry,
        favorite = photo.favorite,
        permissions = photo.permissions,
        mountType = photo.mountType,
        ownerId = photo.ownerId,
        hasPreview = photo.hasPreview,
        blurHash = photo.blurHash,
        livePhotoPeer = photo.livePhotoPeer,
        isLivePhotoVideo = photo.hidden && kind == MediaKind.VIDEO,
        caption = photo.caption,
    )
}

/** A file only known from a person's photos (outside the timeline folders), for the viewer, share and save. */
fun PersonItemEntity.toMediaItem() = MediaItem(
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
