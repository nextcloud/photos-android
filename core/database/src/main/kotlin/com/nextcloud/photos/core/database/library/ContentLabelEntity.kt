/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What this device recognised in a photo's preview for search (SR-7, as iOS `visionLabel`), valid for [etag]: the
 * labels (space-separated lower-case English words, "dog beach") and the text read in it (lines). Empty when nothing
 * was found: the photo was looked at and is not looked at again until it changes. Never uploaded; turning the
 * recognition off deletes the rows.
 */
@Entity(
    tableName = "ml_label",
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ContentLabelEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val labels: String,
    val text: String,
    /** When it was recognised, in epoch milliseconds. */
    @ColumnInfo(name = "labeled_at") val labeledAt: Long,
)

/** Full-text index over the labels and text (rowid = file id), searched with the index of `media` (SR-3). */
@Fts4(contentEntity = ContentLabelEntity::class)
@Entity(tableName = "ml_label_fts")
data class ContentLabelFtsEntity(val labels: String, val text: String)

/** A photo still to look at. */
data class ContentLabelTodo(@ColumnInfo(name = "file_id") val fileId: Long, val etag: String)

/** How far the recognition got: photos that can be looked at, and those looked at in their current version. */
data class ContentLabelCounts(val total: Int, val labeled: Int)

/** Which photos are looked at: images with a preview, not archived (never searched), not Live Photo videos. */
private const val RECOGNIZABLE =
    "m.kind = 'IMAGE' AND m.is_live_photo_video = 0 AND m.has_preview = 1 AND m.source_root != '$ARCHIVE_ROOT'"

@Dao
interface ContentLabelDao {
    /** Photos whose current version was not looked at yet, newest first (as the user scrolls the timeline). */
    @Query(
        """
        SELECT m.file_id, m.etag FROM media m
            LEFT JOIN ml_label l ON l.file_id = m.file_id AND l.etag = m.etag
        WHERE l.file_id IS NULL AND $RECOGNIZABLE
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    suspend fun todo(): List<ContentLabelTodo>

    @Query(
        """
        SELECT COUNT(*) AS total, COUNT(l.file_id) AS labeled FROM media m
            LEFT JOIN ml_label l ON l.file_id = m.file_id AND l.etag = m.etag
        WHERE $RECOGNIZABLE
        """,
    )
    fun observeCounts(): Flow<ContentLabelCounts>

    @Query("SELECT * FROM ml_label WHERE file_id = :fileId")
    suspend fun get(fileId: Long): ContentLabelEntity?

    @Upsert
    suspend fun upsert(rows: List<ContentLabelEntity>)

    @Query("SELECT file_id FROM media WHERE file_id IN (:fileIds)")
    suspend fun existing(fileIds: List<Long>): List<Long>

    /** Stores the rows of files still in the index (a sync may have removed some meanwhile). */
    @Transaction
    suspend fun store(rows: List<ContentLabelEntity>) {
        val existing = existing(rows.map { it.fileId }).toSet()
        upsert(rows.filter { it.fileId in existing })
    }

    /** Forgets everything recognised (the user turned the recognition off). */
    @Query("DELETE FROM ml_label")
    suspend fun deleteAll()
}
