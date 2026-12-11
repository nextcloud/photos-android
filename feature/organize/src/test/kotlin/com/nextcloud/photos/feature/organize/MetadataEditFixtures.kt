/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import com.nextcloud.photos.core.domain.organize.GeoTrack
import com.nextcloud.photos.core.domain.organize.PhotoCapture
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataProblem
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Photos of a trip for the sheet's tests: three of the user's, one shared with them. */
internal object MetadataEditFixtures {
    val berlin: ZoneId = ZoneId.of("Europe/Berlin")

    /** 14 June 2024 09:12 on the camera's clock, read as UTC. */
    val wall: Long = LocalDateTime.of(2024, 6, 14, 9, 12).toEpochSecond(ZoneOffset.UTC)

    fun item(
        fileId: Long,
        name: String,
        latitude: Double? = null,
        longitude: Double? = null,
        owner: String? = "alice",
    ) = MediaItem(
        fileId = fileId, path = "/Photos/$name", name = name, mimeType = "image/jpeg", kind = MediaKind.IMAGE,
        size = 1, etag = "e$fileId", modifiedTime = wall, uploadTime = null, captureTime = wall, width = null,
        height = null, latitude = latitude, longitude = longitude, place = null, placeCountry = null,
        favorite = false, permissions = "RGDNVW", mountType = if (owner == "alice") null else "shared",
        ownerId = owner, hasPreview = true, blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false,
        caption = null,
    )

    val photos = listOf(
        EditablePhoto(item(1, "IMG_0001.jpg", 38.7174, -9.1331), PhotoCapture(1, wall, wall, OFFSET)),
        EditablePhoto(item(2, "IMG_0002.jpg"), PhotoCapture(2, wall + MINUTES_12, wall + MINUTES_12, OFFSET)),
        EditablePhoto(item(3, "IMG_0003.jpg"), PhotoCapture(3, wall + HOUR, wall + HOUR, null)),
        EditablePhoto(
            item(4, "From Bob.jpg", owner = "bob"),
            PhotoCapture(4, wall + 2 * HOUR, null, null),
            MetadataProblem.READ_ONLY,
        ),
    )

    /** A walk in Lisbon from 08:00 to 08:30 UTC, a point every 10 minutes. */
    val track = GeoTrack.of(
        (0..3).map { step ->
            GeoTrack.Point((wall - 72 * 60 + step * 600L) * 1000, 38.70 + step * 0.01, -9.14 + step * 0.01)
        },
    )

    val state = MetadataEditUiState(loaded = true, photos = photos, deviceZone = berlin)

    private const val OFFSET = 3_600
    private const val HOUR = 3_600L
    private const val MINUTES_12 = 720L
}
