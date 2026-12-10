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
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** The library index (SPEC §5.3, iOS §5.4.2 `media`). Indexes follow the timeline and map queries. */
@Serializable
@Entity(
    tableName = "media",
    indices = [
        Index(value = ["capture_time"]),
        Index(value = ["kind", "capture_time"]),
        Index(value = ["favorite"]),
        Index(value = ["place"]),
        Index(value = ["latitude", "longitude"]),
        Index(value = ["live_photo_peer"]),
        Index(value = ["path"]),
    ],
)
data class MediaEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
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
    /** Which timeline folder the item was found under. */
    @ColumnInfo(name = "source_root") val sourceRoot: String,
    /** Generation of the reconciliation that last saw the item (SPEC §5.3). */
    @ColumnInfo(name = "sync_generation") val syncGeneration: Long,
)

/** Full-text index over the searchable text of an item (SPEC §5.3 media_fts). */
@Fts4(contentEntity = MediaEntity::class)
@Entity(tableName = "media_fts")
data class MediaFtsEntity(
    val name: String,
    val path: String,
    val place: String?,
    @ColumnInfo(name = "place_country") val placeCountry: String?,
    val caption: String?,
)

/** Sync bookkeeping per timeline folder (iOS §5.4.2 `syncState`). */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val root: String,
    @ColumnInfo(name = "root_etag") val rootEtag: String?,
    @ColumnInfo(name = "last_full_sync") val lastFullSync: Long?,
    @ColumnInfo(name = "last_delta_sync") val lastDeltaSync: Long?,
    @ColumnInfo(name = "last_reconciliation") val lastReconciliation: Long?,
    /** Keyset cursor of an unfinished initial sync, so it continues after a restart. */
    @ColumnInfo(name = "cursor_time") val cursorTime: Long?,
    @ColumnInfo(name = "cursor_file_ids") val cursorFileIds: List<Long>?,
)

/** Queued writes (SPEC §4.2 outbox), applied to the index optimistically and sent by a worker. */
@Entity(
    tableName = "outbox",
    indices = [Index(value = ["file_id"]), Index(value = ["album_id"]), Index(value = ["state", "next_attempt_at"])],
)
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    /** JSON with the operation's parameters. */
    val payload: String,
    @ColumnInfo(name = "file_id") val fileId: Long?,
    /** ETag of the file when the operation was queued (If-Match). */
    val etag: String?,
    /** QUEUED, RUNNING, FAILED */
    val state: String,
    val attempts: Int = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Long,
    /** The album the operation changes; operations of one album run one after another in queue order. */
    @ColumnInfo(name = "album_id") val albumId: Long? = null,
)

/**
 * What the app read from a file's header (SPEC §5.4, §6.4): the duration of a video and where the video of a motion
 * photo lies. Valid for [etag]; a row exists once the file was read, with nulls for "nothing found".
 */
@Entity(
    tableName = "media_probe",
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MediaProbeEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "motion_offset") val motionOffset: Long?,
    @ColumnInfo(name = "motion_length") val motionLength: Long?,
)

/**
 * When and in which time zone a photo was taken, from its EXIF (TL-2): `DateTimeOriginal` as that wall-clock time
 * in UTC and `OffsetTimeOriginal` in seconds. Valid for [etag]; a row exists once the EXIF was read, with nulls for
 * "none".
 */
@Entity(
    tableName = "media_capture",
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MediaCaptureEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    @ColumnInfo(name = "local_time") val localTime: Long?,
    @ColumnInfo(name = "capture_offset") val captureOffset: Int?,
    /** The camera data of Insights (SPEC §7.8, as iOS `photoExif`); null in rows read before it ([facts] false). */
    @Embedded val camera: CaptureCamera? = null,
    /** Whether [camera] was read with this row; rows from before Insights are read again once. */
    @ColumnInfo(defaultValue = "0") val facts: Boolean = false,
)

/** A photo of the library with its camera data, for Insights (SPEC §7.8). */
data class InsightsCaptureRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    @ColumnInfo(name = "local_time") val localTime: Long?,
    @ColumnInfo(name = "capture_offset") val captureOffset: Int?,
    @Embedded val camera: CaptureCamera?,
)

/** What Insights keeps of a photo's EXIF (as iOS `ExifFacts`, without the hour, which comes from the local time). */
data class CaptureCamera(
    @ColumnInfo(name = "camera") val camera: String?,
    @ColumnInfo(name = "lens") val lens: String?,
    /** Millimetres. */
    @ColumnInfo(name = "focal_length") val focalLength: Double?,
    @ColumnInfo(name = "focal_length_35") val focalLength35: Double?,
    @ColumnInfo(name = "aperture") val aperture: Double?,
    @ColumnInfo(name = "iso") val iso: Int?,
    /** Seconds. */
    @ColumnInfo(name = "exposure") val exposure: Double?,
)
