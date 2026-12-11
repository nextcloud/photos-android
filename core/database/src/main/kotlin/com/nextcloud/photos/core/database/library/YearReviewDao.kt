/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query

/** One photo or video for the year in review (SPEC §8, as iOS `yearReviewItems`). */
data class YearReviewRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val kind: String,
    val favorite: Boolean,
    val latitude: Double?,
    val longitude: Double?,
    val place: String?,
    @ColumnInfo(name = "place_country") val placeCountry: String?,
    @ColumnInfo(name = "local_time") val localTime: Long?,
    @ColumnInfo(name = "capture_offset") val captureOffset: Int?,
)

/** A named person in a photo, or the labels the device found in it. */
data class FileName(@ColumnInfo(name = "file_id") val fileId: Long, val name: String)

/** A named person's face in a photo, with the photo's size and ETag (the round face of the people card). */
data class YearReviewFace(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val name: String,
    val etag: String,
    val width: Int?,
    val height: Int?,
    @ColumnInfo(name = "face_x") val faceX: Double?,
    @ColumnInfo(name = "face_y") val faceY: Double?,
    @ColumnInfo(name = "face_width") val faceWidth: Double?,
    @ColumnInfo(name = "face_height") val faceHeight: Double?,
)

/** The year in review's reads of the index: photos, their people (not hidden) and their on-device labels. */
@Dao
interface YearReviewDao {
    /** The timeline's photos and videos; hidden Live Photo videos and archived items are left out. */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.favorite, m.latitude, m.longitude, m.place, m.place_country,
            c.local_time, c.capture_offset
        FROM media m LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
        """,
    )
    suspend fun items(): List<YearReviewRow>

    /** Who is in which photo: people hidden on this device are left out. */
    @Query(
        """
        SELECT DISTINCT i.file_id, p.name FROM person_item i JOIN person p ON p.id = i.person_id
        WHERE p.hidden = 0
        """,
    )
    suspend fun people(): List<FileName>

    /** The faces of named people (not hidden) in [fileIds], with the photos' sizes. */
    @Query(
        """
        SELECT i.file_id, p.name, m.etag, m.width, m.height, i.face_x, i.face_y, i.face_width, i.face_height
        FROM person_item i JOIN person p ON p.id = i.person_id JOIN media m ON m.file_id = i.file_id
        WHERE p.hidden = 0 AND i.file_id IN (:fileIds)
        """,
    )
    suspend fun faces(fileIds: List<Long>): List<YearReviewFace>

    /** The labels found on this device, for the photo's current version. */
    @Query(
        """
        SELECT l.file_id, l.labels AS name FROM ml_label l JOIN media m ON m.file_id = l.file_id AND m.etag = l.etag
        WHERE l.labels != ''
        """,
    )
    suspend fun labels(): List<FileName>

    /** The current ETags of [fileIds] (for their previews). */
    @Query("SELECT file_id, etag AS name FROM media WHERE file_id IN (:fileIds)")
    suspend fun etags(fileIds: List<Long>): List<FileName>
}
