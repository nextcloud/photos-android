/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import kotlinx.serialization.Serializable

/**
 * A folder of the Folders or the "Shared with you" view (FS-1, FS-2) as last read, so that both open offline and at
 * once. [view] tells the two apart: the root "/" is in both.
 */
@Entity(
    tableName = "folder",
    primaryKeys = ["view", "path"],
    indices = [Index(value = ["view", "parent"])],
)
data class FolderEntity(
    /** "FOLDERS" or "SHARED". */
    val view: String,
    /** Below the user's files root, for example "/Photos/2025"; "/" for the root. */
    val path: String,
    /** The folder it was listed in; null for the root. */
    val parent: String?,
    val name: String,
    @ColumnInfo(name = "file_id") val fileId: Long?,
    val etag: String?,
    /** `nc:mount-type`: null for own storage, "shared" or "group". */
    @ColumnInfo(name = "mount_type") val mountType: String?,
    @ColumnInfo(name = "owner_id") val ownerId: String?,
    /** Who shared it, as the server names them. */
    @ColumnInfo(name = "owner_name") val ownerName: String?,
    val permissions: String?,
    /** Up to four photos of its mosaic, comma-separated `<fileId>:<etag>`. */
    @ColumnInfo(defaultValue = "") val previews: String = "",
    /** The folder's [etag] when [previews] were read; they are read again when it changed. */
    @ColumnInfo(name = "previews_etag") val previewsEtag: String? = null,
    /** When its content was last read from the server (epoch millis); null: never opened. */
    @ColumnInfo(name = "content_fetched_at") val contentFetchedAt: Long? = null,
)

/** A photo or video directly in a folder of the Folders or "Shared with you" view (FS-1, FS-2). */
@Serializable
@Entity(
    tableName = "folder_item",
    primaryKeys = ["folder", "file_id"],
    indices = [Index(value = ["file_id"])],
)
data class FolderItemEntity(
    /** The folder's path below the user's files root. */
    val folder: String,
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
