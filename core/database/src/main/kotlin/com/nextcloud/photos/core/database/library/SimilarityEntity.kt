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
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What this device worked out about a photo for "Similar shots" (SPEC §7.15), valid for [etag]: its perceptual hashes
 * (dHash, pHash; null when its preview could not be read) and the best-shot analysis ([signals], JSON in the iOS
 * `BestShot.Signals` shape; null while not analysed, [signalsTried] once tried, so a failure is not tried again until
 * the file changes). Never uploaded.
 */
@Entity(
    tableName = "media_similarity",
    foreignKeys = [
        ForeignKey(
            entity = MediaEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SimilarityEntity(
    @PrimaryKey @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val dhash: Long?,
    val phash: Long?,
    val signals: String? = null,
    @ColumnInfo(name = "signals_tried") val signalsTried: Boolean = false,
)

/** A photo still to hash. */
data class SimilarityTodo(@ColumnInfo(name = "file_id") val fileId: Long, val etag: String)

/** A hashed photo, as the grouping into series needs it (a few columns, cheap for the whole library). */
data class SimilarityRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val path: String,
    val name: String,
    val size: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val favorite: Boolean,
    val permissions: String?,
    val dhash: Long,
    val phash: Long,
    val signals: String?,
    @ColumnInfo(name = "signals_tried") val signalsTried: Boolean,
)

/** How far the comparison got: photos that can be compared, and those compared (or tried) in their version. */
data class SimilarityCounts(val total: Int, val compared: Int)

/** Which photos can be compared for similar shots: images with a preview, not archived, not Live Photo videos. */
private const val COMPARABLE =
    "m.kind = 'IMAGE' AND m.is_live_photo_video = 0 AND m.has_preview = 1 AND m.source_root != '$ARCHIVE_ROOT'"

@Dao
interface SimilarityDao {
    /** Photos whose current version has no hashes yet, newest first. */
    @Query(
        """
        SELECT m.file_id, m.etag FROM media m
            LEFT JOIN media_similarity s ON s.file_id = m.file_id AND s.etag = m.etag
        WHERE s.file_id IS NULL AND $COMPARABLE
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    suspend fun unhashed(): List<SimilarityTodo>

    /** The hashed photos in time order (as iOS feeds `SimilarShots.Builder` from a cursor). */
    @Query(
        """
        SELECT m.file_id, m.etag, m.path, m.name, m.size, m.capture_time, m.favorite, m.permissions,
            s.dhash, s.phash, s.signals, s.signals_tried
        FROM media m JOIN media_similarity s ON s.file_id = m.file_id AND s.etag = m.etag
        WHERE s.dhash IS NOT NULL AND s.phash IS NOT NULL AND $COMPARABLE
        ORDER BY m.capture_time, m.file_id
        """,
    )
    suspend fun hashed(): List<SimilarityRow>

    /** [hashed], again whenever the index or the hashes change. */
    @Query(
        """
        SELECT m.file_id, m.etag, m.path, m.name, m.size, m.capture_time, m.favorite, m.permissions,
            s.dhash, s.phash, s.signals, s.signals_tried
        FROM media m JOIN media_similarity s ON s.file_id = m.file_id AND s.etag = m.etag
        WHERE s.dhash IS NOT NULL AND s.phash IS NOT NULL AND $COMPARABLE
        ORDER BY m.capture_time, m.file_id
        """,
    )
    fun observeHashed(): Flow<List<SimilarityRow>>

    @Query(
        """
        SELECT COUNT(*) AS total, COUNT(s.file_id) AS compared FROM media m
            LEFT JOIN media_similarity s ON s.file_id = m.file_id AND s.etag = m.etag
        WHERE $COMPARABLE
        """,
    )
    fun observeCounts(): Flow<SimilarityCounts>

    @Upsert
    suspend fun upsert(rows: List<SimilarityEntity>)

    @Query("SELECT file_id FROM media WHERE file_id IN (:fileIds)")
    suspend fun existing(fileIds: List<Long>): List<Long>

    /** Stores the rows of files still in the index (a sync may have removed some meanwhile). */
    @Transaction
    suspend fun store(rows: List<SimilarityEntity>) {
        val existing = existing(rows.map { it.fileId }).toSet()
        upsert(rows.filter { it.fileId in existing })
    }

    /** Everything compared ("Find similar photos" turned off, as iOS deletes the stored prints). */
    @Query("DELETE FROM media_similarity")
    suspend fun deleteAll()

    /** Keeps what the best-shot analysis found for the version [etag] of a photo (null: it failed). */
    @Query(
        "UPDATE media_similarity SET signals = :signals, signals_tried = 1 WHERE file_id = :fileId AND etag = :etag",
    )
    suspend fun setSignals(fileId: Long, etag: String, signals: String?)
}
