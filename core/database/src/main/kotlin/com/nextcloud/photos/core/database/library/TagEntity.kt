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
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * A system tag the account has seen (SPEC §7.10, TG-1…TG-3): from the server's tags in use on images (with [count]
 * and [coverFileId]), from the list of all tags (tag picker) or from a photo's tags.
 */
@Entity(tableName = "tag")
data class TagEntity(
    /** The server's tag id. */
    @PrimaryKey val id: Long,
    val name: String,
    @ColumnInfo(name = "user_visible") val userVisible: Boolean,
    @ColumnInfo(name = "user_assignable") val userAssignable: Boolean,
    @ColumnInfo(name = "can_assign") val canAssign: Boolean,
    /** `#rrggbb`, where the server has tag colours. */
    val color: String?,
    /** On how many of the user's images it is, as the server counts them; null while it is on none. */
    val count: Int?,
    @ColumnInfo(name = "cover_file_id") val coverFileId: Long?,
    /** [count] when its files ([TagMemberEntity]) were last read; -1: read them again. */
    @ColumnInfo(name = "members_count", defaultValue = "-1") val membersCount: Int = -1,
    /** When its files were last read (epoch millis); they are read again once a day even when [count] is the same. */
    @ColumnInfo(name = "members_read_at") val membersReadAt: Long? = null,
    /** When its photos ([TagItemEntity]) were last read from the server (epoch millis); null: never opened. */
    @ColumnInfo(name = "content_fetched_at") val contentFetchedAt: Long? = null,
)

/**
 * A file that has a tag (SPEC §7.10): the memberships for search (SR-3, `media_tag` of SPEC §5.3), the info pane and
 * the tag picker; file ids only, also of files that are not in the timeline.
 */
@Entity(
    tableName = "media_tag",
    primaryKeys = ["tag_id", "file_id"],
    indices = [Index(value = ["file_id"])],
)
data class TagMemberEntity(
    @ColumnInfo(name = "tag_id") val tagId: Long,
    @ColumnInfo(name = "file_id") val fileId: Long,
)

/**
 * A photo or video of a tag as last read with the tag's photos (TG-3), with what the grid and the viewer need: tags
 * are on files in any folder, also outside the timeline folders.
 */
@Serializable
@Entity(
    tableName = "tag_item",
    primaryKeys = ["tag_id", "file_id"],
    indices = [Index(value = ["file_id"])],
)
data class TagItemEntity(
    @ColumnInfo(name = "tag_id") val tagId: Long,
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

/** A tag with its cover's version, where the cover is a known file. */
data class TagRow(
    @androidx.room.Embedded val tag: TagEntity,
    @ColumnInfo(name = "cover_etag") val coverEtag: String?,
    /** How many files have it here; tags given on this device show before the server counts them. */
    @ColumnInfo(name = "member_count") val memberCount: Int,
)

/** A file and the name of a tag it has. */
data class NamedMember(@ColumnInfo(name = "file_id") val fileId: Long, val name: String)
