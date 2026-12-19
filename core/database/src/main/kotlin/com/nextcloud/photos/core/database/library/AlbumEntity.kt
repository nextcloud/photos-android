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
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * An own album (SPEC §5.3 `album`, as iOS `album`), or one another user shared with the user ([owner] set, SH-3). [id]
 * is local, so an album keeps it when renamed and has one before the server knows it.
 */
@Entity(tableName = "album", indices = [Index(value = ["remote_name"])])
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The name the user sees, also while a rename is queued; a shared album's title without `" (<owner>)"`. */
    val name: String,
    /** The name on the server; null until a queued create reached it. */
    @ColumnInfo(name = "remote_name") val remoteName: String?,
    val location: String = "",
    /** `nc:nbItems` from the last listing. */
    @ColumnInfo(name = "item_count") val itemCount: Int = 0,
    /** `nc:last-photo`. */
    @ColumnInfo(name = "last_photo") val lastPhoto: Long? = null,
    @ColumnInfo(name = "date_start") val dateStart: Long? = null,
    @ColumnInfo(name = "date_end") val dateEnd: Long? = null,
    /** A queued delete hides it until it reached the server. */
    val deleted: Boolean = false,
    /** When its content was last read from the server (epoch millis); null: [AlbumItemEntity] rows may be partial. */
    @ColumnInfo(name = "content_fetched_at") val contentFetchedAt: Long? = null,
    /** `nc:description` (AL-3; Photos with the extended API). */
    @ColumnInfo(defaultValue = "") val description: String = "",
    /** `nc:cover`, the cover the owner chose on the server (AL-7; Photos with the extended API). */
    @ColumnInfo(name = "server_cover") val serverCover: Long? = null,
    /** The cover chosen in the shared covers file `/.nextcloud-photos/album-covers.json` (AL-7, SPEC §11). */
    @ColumnInfo(name = "chosen_cover") val chosenCover: Long? = null,
    /** `d:getlastmodified` in epoch seconds (Photos with the extended API), for "Recently changed" (AL-1). */
    @ColumnInfo(name = "last_modified") val lastModified: Long? = null,
    /** User id of who shared the album with the user (SH-3); null for an own album. */
    val owner: String? = null,
    /** Their display name. */
    @ColumnInfo(name = "owner_name") val ownerName: String? = null,
    /**
     * Who an own album is shared with (SH-1, SH-2) as the last listing or the share sheet saw it, as the JSON list of
     * `nc:collaborators` (`[{"id":"bob","label":"Bob","type":0}]`); empty when not shared or not read yet.
     */
    @ColumnInfo(defaultValue = "") val collaborators: String = "",
    /** The album's smart filters (AL-6) as the JSON of `nc:filters`; empty without. */
    @ColumnInfo(defaultValue = "") val filters: String = "",
)

/**
 * A photo or video in an album (SPEC §5.3 `album_item`), with what a tile and the viewer need, because an album can
 * hold files outside the timeline folders (they are not in `media`).
 */
@Serializable
@Entity(
    tableName = "album_item",
    primaryKeys = ["album_id", "file_id"],
    indices = [Index(value = ["file_id"])],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["album_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AlbumItemEntity(
    @ColumnInfo(name = "album_id") val albumId: Long,
    @ColumnInfo(name = "file_id") val fileId: Long,
    /** `<fileid>-<filename>` on the server; removes it from the album. */
    @ColumnInfo(name = "child_name") val childName: String,
    /** "user", or "filters" when a smart filter pulled it in (it cannot be removed). */
    val origin: String?,
    /**
     * Below the user's files root; for another user's photo in a shared album its path in the album below the WebDAV
     * root (`MediaPaths`, SH-3).
     */
    val path: String,
    val name: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    /** "IMAGE" or "VIDEO" */
    val kind: String,
    val size: Long,
    val etag: String,
    @ColumnInfo(name = "modified_time") val modifiedTime: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val width: Int?,
    val height: Int?,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    val favorite: Boolean,
    val permissions: String?,
    @ColumnInfo(name = "has_preview") val hasPreview: Boolean,
    @ColumnInfo(name = "blur_hash") val blurHash: String?,
    @ColumnInfo(name = "live_photo_peer") val livePhotoPeer: Long?,
    @ColumnInfo(name = "is_live_photo_video") val isLivePhotoVideo: Boolean,
)

/** An album's card: the album and what is known about its cover photo. */
data class AlbumRow(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "remote_name") val remoteName: String?,
    val location: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "date_start") val dateStart: Long?,
    @ColumnInfo(name = "date_end") val dateEnd: Long?,
    @ColumnInfo(name = "cover_file_id") val coverFileId: Long?,
    @ColumnInfo(name = "cover_etag") val coverEtag: String?,
    @ColumnInfo(name = "cover_blur_hash") val coverBlurHash: String?,
    /** Operations of this album still in the outbox. */
    val pending: Int,
    /** Made available offline (AL-8, SPEC §7.19). */
    val offline: Boolean = false,
    val description: String = "",
    @ColumnInfo(name = "last_modified") val lastModified: Long? = null,
    /** The cover is one the user chose (covers file or `nc:cover`), not the server's pick. */
    @ColumnInfo(name = "cover_chosen") val coverChosen: Boolean = false,
    /** Shared with the user by this user (SH-3); null for an own album. */
    val owner: String? = null,
    @ColumnInfo(name = "owner_name") val ownerName: String? = null,
    /** [AlbumEntity.collaborators]. */
    val collaborators: String = "",
    /** [AlbumEntity.filters]. */
    val filters: String = "",
)

/**
 * A photo only known as an album member (SR-3): not in the index, in one or more own or shared albums, with the titles
 * and ids of its albums (separated by [AlbumOnlyRow.SEPARATOR] and ",").
 */
data class AlbumOnlyRow(
    @Embedded val timeline: TimelineRow,
    val name: String,
    val place: String?,
    val titles: String,
    @ColumnInfo(name = "album_ids") val albumIds: String,
) {
    companion object {
        /** Between album titles (the unit separator, never in a title). */
        const val SEPARATOR = "\u001F"
    }
}
