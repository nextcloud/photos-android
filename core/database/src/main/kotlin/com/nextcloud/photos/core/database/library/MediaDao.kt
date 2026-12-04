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
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** What the timeline grid needs per tile; small enough to keep 100 000 rows in memory (SPEC §13). */
data class TimelineRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val kind: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    val etag: String,
    val width: Int?,
    val height: Int?,
    val favorite: Boolean,
    @ColumnInfo(name = "live_photo_peer") val livePhotoPeer: Long?,
    @ColumnInfo(name = "blur_hash") val blurHash: String?,
    val path: String,
    @ColumnInfo(name = "has_preview") val hasPreview: Boolean,
)

/** Cheap per-item state for the reconciliation (iOS §5.4.4). */
data class ReconcileRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val path: String,
    val favorite: Boolean,
    val place: String?,
)

@Dao
interface MediaDao {
    /**
     * The timeline, newest first (TL-1, TL-2). Hidden Live Photo videos are never listed.
     * @param kind "IMAGE", "VIDEO" or null for both
     */
    @Query(
        """
        SELECT file_id, capture_time, kind, mime_type, etag, width, height, favorite, live_photo_peer, blur_hash, path,
            has_preview
        FROM media
        WHERE is_live_photo_video = 0
          AND (:kind IS NULL OR kind = :kind)
          AND (:favoritesOnly = 0 OR favorite = 1)
        ORDER BY capture_time DESC, file_id DESC
        """,
    )
    fun observeTimeline(kind: String?, favoritesOnly: Boolean): Flow<List<TimelineRow>>

    @Query("SELECT * FROM media WHERE file_id = :fileId")
    suspend fun get(fileId: Long): MediaEntity?

    @Query("SELECT * FROM media WHERE file_id = :fileId")
    fun observe(fileId: Long): Flow<MediaEntity?>

    @Query("SELECT * FROM media WHERE file_id IN (:fileIds)")
    suspend fun getAll(fileIds: List<Long>): List<MediaEntity>

    @Query("SELECT file_id, etag, path, favorite, place FROM media WHERE source_root = :root")
    suspend fun reconcileRows(root: String): List<ReconcileRow>

    @Query("SELECT file_id FROM media WHERE favorite = 1 AND source_root = :root")
    suspend fun favoriteIds(root: String): List<Long>

    @Query("SELECT COUNT(*) FROM media WHERE is_live_photo_video = 0")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(items: List<MediaEntity>)

    @Query("UPDATE media SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)

    @Query("DELETE FROM media WHERE file_id IN (:fileIds)")
    suspend fun delete(fileIds: List<Long>)

    /** Items of [root] the latest complete listing did not contain. */
    @Query("DELETE FROM media WHERE source_root = :root AND sync_generation < :generation")
    suspend fun deleteNotSeenSince(root: String, generation: Long): Int

    @Query("UPDATE media SET sync_generation = :generation WHERE file_id IN (:fileIds)")
    suspend fun markSeen(fileIds: List<Long>, generation: Long)

    /** Full-text search over name, path, place, country and caption (prefix match). */
    @Query(
        """
        SELECT media.* FROM media JOIN media_fts ON media.rowid = media_fts.rowid
        WHERE media_fts MATCH :query AND media.is_live_photo_video = 0
        ORDER BY media.capture_time DESC
        LIMIT :limit
        """,
    )
    suspend fun search(query: String, limit: Int): List<MediaEntity>

    /** Upserts a page, except rows of files with queued operations (server wins for everything else, iOS §5.4.5). */
    @Transaction
    suspend fun upsertExceptPending(items: List<MediaEntity>, pending: Set<Long>) {
        upsert(items.filterNot { it.fileId in pending })
    }
}

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE root = :root")
    suspend fun get(root: String): SyncStateEntity?

    @Query("SELECT * FROM sync_state")
    fun observeAll(): Flow<List<SyncStateEntity>>

    @Upsert
    suspend fun upsert(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE root NOT IN (:roots)")
    suspend fun deleteOtherRoots(roots: List<String>)

    /** Items of folders that are no longer timeline folders (TL-7). */
    @Query("DELETE FROM media WHERE source_root NOT IN (:roots)")
    suspend fun deleteItemsOfOtherRoots(roots: List<String>): Int
}

@Dao
interface OutboxDao {
    @Upsert
    suspend fun upsert(operation: OutboxEntity): Long

    @Query("SELECT * FROM outbox WHERE state = 'QUEUED' AND next_attempt_at <= :now ORDER BY id LIMIT :limit")
    suspend fun due(now: Long, limit: Int): List<OutboxEntity>

    @Query("SELECT DISTINCT file_id FROM outbox WHERE file_id IS NOT NULL AND state != 'FAILED'")
    suspend fun pendingFileIds(): List<Long>

    @Query("SELECT COUNT(*) FROM outbox WHERE state != 'FAILED'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT MIN(next_attempt_at) FROM outbox WHERE state = 'QUEUED'")
    suspend fun nextAttemptAt(): Long?

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM outbox WHERE id = :id")
    suspend fun get(id: Long): OutboxEntity?

    /** Operations queued earlier for the same file (they run first, iOS §5.4.5). */
    @Query("SELECT COUNT(*) FROM outbox WHERE file_id = :fileId AND id < :id AND state != 'FAILED'")
    suspend fun earlierFor(fileId: Long, id: Long): Int
}
