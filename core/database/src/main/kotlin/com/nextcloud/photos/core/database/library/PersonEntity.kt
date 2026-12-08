/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * A person of the Recognize app as last read (SPEC §7.9, PE-2, `person` of SPEC §5.3), so the people show offline. The
 * server's list replaces it, except [hidden], which is kept on this device only (Recognize cannot hide a person).
 */
@Entity(tableName = "person", indices = [Index(value = ["name"])])
data class PersonEntity(
    /** Recognize's cluster id; stays the same when the person is renamed. */
    @PrimaryKey val id: Long,
    /** What addresses the person on the server: the name, or the cluster id while it has none. */
    val name: String,
    /** How many faces the server counts. */
    val count: Int,
    @ColumnInfo(name = "cover_file_id") val coverFileId: Long?,
    /** The face on the cover, as fractions of the photo (`nc:face-preview-image`). */
    @ColumnInfo(name = "cover_x") val coverX: Double?,
    @ColumnInfo(name = "cover_y") val coverY: Double?,
    @ColumnInfo(name = "cover_width") val coverWidth: Double?,
    @ColumnInfo(name = "cover_height") val coverHeight: Double?,
    /** Hidden from the People list on this device (as iOS). */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
    /** When the person's photos ([PersonItemEntity]) were last read (epoch millis); null: never opened. */
    @ColumnInfo(name = "content_fetched_at") val contentFetchedAt: Long? = null,
)

/**
 * One face of a person with its photo (PE-3, `personItem` of iOS, `face` of SPEC §5.3), as last read with the person's
 * photos: a photo with two faces of the person has two rows. Faces are found in any folder, also outside the timeline
 * folders, so the row has what the grid and the viewer need.
 */
@Serializable
@Entity(
    tableName = "person_item",
    primaryKeys = ["person_id", "detection_id"],
    indices = [Index(value = ["file_id"])],
)
data class PersonItemEntity(
    @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "detection_id") val detectionId: Long,
    /** `<detectionId>-<filename>`, what addresses the face on the server (PE-5). */
    @ColumnInfo(name = "child_name") val childName: String,
    @ColumnInfo(name = "face_x") val faceX: Double?,
    @ColumnInfo(name = "face_y") val faceY: Double?,
    @ColumnInfo(name = "face_width") val faceWidth: Double?,
    @ColumnInfo(name = "face_height") val faceHeight: Double?,
    @ColumnInfo(name = "file_id") val fileId: Long,
    val path: String,
    val name: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    /** "IMAGE" or "VIDEO" */
    val kind: String,
    val size: Long,
    val etag: String,
    @ColumnInfo(name = "modified_time") val modifiedTime: Long,
    @ColumnInfo(name = "upload_time") val uploadTime: Long?,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val width: Int?,
    val height: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    @ColumnInfo(name = "place_country") val placeCountry: String?,
    val favorite: Boolean,
    val permissions: String?,
    @ColumnInfo(name = "mount_type") val mountType: String?,
    @ColumnInfo(name = "owner_id") val ownerId: String?,
    @ColumnInfo(name = "has_preview") val hasPreview: Boolean,
    @ColumnInfo(name = "blur_hash") val blurHash: String?,
    @ColumnInfo(name = "live_photo_peer") val livePhotoPeer: Long?,
    @ColumnInfo(name = "is_live_photo_video") val isLivePhotoVideo: Boolean,
    val caption: String?,
)

/** A person with what the device knows of its cover photo. */
data class PersonRow(
    @Embedded val person: PersonEntity,
    @ColumnInfo(name = "cover_etag") val coverEtag: String?,
    @ColumnInfo(name = "cover_photo_width") val coverPhotoWidth: Int?,
    @ColumnInfo(name = "cover_photo_height") val coverPhotoHeight: Int?,
)
