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
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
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
    /** Duration of a video, once read from its header (§6.4). */
    @ColumnInfo(name = "duration_ms") val durationMs: Long? = null,
    /** Length of the video of a motion photo, once found (§5.4). */
    @ColumnInfo(name = "motion_length") val motionLength: Long? = null,
    /** EXIF `DateTimeOriginal` as UTC, once read (TL-2). */
    @ColumnInfo(name = "local_time") val localTime: Long? = null,
    /** EXIF `OffsetTimeOriginal` in seconds, once read (TL-2). */
    @ColumnInfo(name = "capture_offset") val captureOffset: Int? = null,
    /** A copy is on the device (SPEC §7.19). */
    @ColumnInfo(name = "available_offline") val availableOffline: Boolean = false,
    /** The user made the file available offline (SPEC §7.19). */
    @ColumnInfo(name = "offline_pinned") val offlinePinned: Boolean = false,
)

/** Cheap per-item state for the reconciliation (iOS §5.4.4). */
data class ReconcileRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val etag: String,
    val path: String,
    val favorite: Boolean,
    val place: String?,
)

/**
 * The archive folder (SPEC §7.13, `ArchivePaths.ROOT` in core/model): items synced from it are archived. Repeated here
 * because the queries need a constant.
 */
const val ARCHIVE_ROOT = "/.archive"

/** What the memory rules need of an item (SPEC §7.12): a few columns, cheap for the whole library. */
data class MemoryRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    @ColumnInfo(name = "capture_time") val captureTime: Long,
    val favorite: Boolean,
    val place: String?,
    val etag: String,
    @ColumnInfo(name = "blur_hash") val blurHash: String?,
    /** EXIF `DateTimeOriginal` as UTC, once read (TL-2). */
    @ColumnInfo(name = "local_time") val localTime: Long?,
    /** EXIF `OffsetTimeOriginal` in seconds, once read (TL-2). */
    @ColumnInfo(name = "capture_offset") val captureOffset: Int?,
)

@Suppress("TooManyFunctions") // the queries of the media index
@Dao
interface MediaDao {
    /** Which of [fileIds] the index has (at most 500 at a time). */
    @Query("SELECT file_id FROM media WHERE file_id IN (:fileIds)")
    suspend fun indexedFileIds(fileIds: List<Long>): List<Long>

    /** The most recently changed file of the user's own files in the index (orphaned recipes' canary). */
    @Query("SELECT file_id FROM media WHERE path NOT LIKE 'dav:%' ORDER BY modified_time DESC LIMIT 1")
    suspend fun newestOwnFileId(): Long?

    /**
     * The timeline, newest first by the server's capture time (TL-1); the repository corrects it with the EXIF read
     * later (TL-2). Hidden Live Photo videos are never listed. Archived items (found below `/.archive`, SPEC §7.13)
     * are only listed with [archived], and then only they.
     * @param kind "IMAGE", "VIDEO" or null for both
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media m LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0
          AND (:kind IS NULL OR m.kind = :kind)
          AND (:favoritesOnly = 0 OR m.favorite = 1)
          AND (m.source_root = '$ARCHIVE_ROOT') = :archived
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    fun observeTimeline(kind: String?, favoritesOnly: Boolean, archived: Boolean = false): Flow<List<TimelineRow>>

    /**
     * What can be added to the album [albumId] (AL-4): the timeline's own files (the server refuses shared ones,
     * `nc:mount-type`) that are not in the album yet, newest first as [observeTimeline].
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media m LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0
          AND m.source_root != '$ARCHIVE_ROOT'
          AND (m.mount_type IS NULL OR m.mount_type = '')
          AND NOT EXISTS(SELECT 1 FROM album_item i WHERE i.album_id = :albumId AND i.file_id = m.file_id)
        ORDER BY m.capture_time DESC, m.file_id DESC
        """,
    )
    fun observeAlbumCandidates(albumId: Long): Flow<List<TimelineRow>>

    /**
     * Every photo and video of the timeline for the memories (SPEC §7.12); hidden Live Photo videos and archived items
     * (§7.13) are left out.
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, m.favorite, m.place, m.etag, m.blur_hash, c.local_time, c.capture_offset
        FROM media m LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeMemoryRows(): Flow<List<MemoryRow>>

    /** How many of the timeline's files are shared with the user (they can't be added to albums, AL-4). */
    @Query(
        """
        SELECT COUNT(*) FROM media
        WHERE is_live_photo_video = 0 AND mount_type IS NOT NULL AND mount_type != '' AND source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeSharedCount(): Flow<Int>

    /**
     * The visible items that can be exact duplicates of another (SPEC §7.15, as iOS `duplicateCandidates`): another
     * visible item has the same size, capture second and pixel size. `Duplicates.groups` over these gives the same
     * groups as over the whole library, without loading every row.
     */
    @Query(
        """
        SELECT m.* FROM media m
        JOIN (
            SELECT size AS k_size, capture_time AS k_time, width AS k_width, height AS k_height FROM media
            WHERE is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT' AND size > 0
              AND width IS NOT NULL AND height IS NOT NULL
            GROUP BY size, capture_time, width, height HAVING COUNT(*) >= 2
        ) k ON m.size = k.k_size AND m.capture_time = k.k_time AND m.width = k.k_width AND m.height = k.k_height
        WHERE m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
        ORDER BY m.capture_time DESC
        """,
    )
    fun observeDuplicateCandidates(): Flow<List<MediaEntity>>

    /**
     * The visible items that can be "Free up space" candidates (SPEC §7.15, as iOS `cleanupCandidates`): videos, PNGs
     * and images whose name or folder has the words of a screenshot (wider than `Cleanup`'s patterns: `%` for the
     * separators, apostrophes and accents). The exact rules stay in `Cleanup` (core/domain).
     */
    @Query(
        """
        SELECT * FROM media
        WHERE is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'
          AND (kind = 'VIDEO' OR (kind = 'IMAGE' AND (lower(mime_type) = 'image/png'
            OR path LIKE '%screen%shot%' OR path LIKE '%bildschirmfoto%' OR path LIKE '%capture d%cran%'
            OR path LIKE '%captura de pantalla%' OR path LIKE '%schermafbeelding%')))
        """,
    )
    fun observeCleanupCandidates(): Flow<List<MediaEntity>>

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

    /** The library's size; archived items are not counted. */
    @Query("SELECT COUNT(*) FROM media WHERE is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(items: List<MediaEntity>)

    /** A file moved into or out of the archive (SPEC §7.13): its new path and the folder it is synced with now. */
    @Query("UPDATE media SET path = :path, source_root = :root WHERE file_id = :fileId")
    suspend fun move(fileId: Long, path: String, root: String)

    /** A renamed file (SPEC §7.16 batch rename): its new path and name. */
    @Query("UPDATE media SET path = :path, name = :name WHERE file_id = :fileId")
    suspend fun rename(fileId: Long, path: String, name: String)

    /** The paths of the index below [folder] (with sub folders; the caller keeps the folder's own files). */
    @Query("SELECT path FROM media WHERE substr(path, 1, length(:folder) + 1) = :folder || '/'")
    suspend fun pathsBelow(folder: String): List<String>

    @Query("UPDATE media SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)

    @Query("DELETE FROM media WHERE file_id IN (:fileIds)")
    suspend fun delete(fileIds: List<Long>)

    /** Items of [root] the latest complete listing did not contain. */
    @Query("DELETE FROM media WHERE source_root = :root AND sync_generation < :generation")
    suspend fun deleteNotSeenSince(root: String, generation: Long): Int

    @Query("UPDATE media SET sync_generation = :generation WHERE file_id IN (:fileIds)")
    suspend fun markSeen(fileIds: List<Long>, generation: Long)

    /** Full-text search over name, path, place, country and caption (prefix match); archived items are left out. */
    @Query(
        """
        SELECT media.* FROM media JOIN media_fts ON media.rowid = media_fts.rowid
        WHERE media_fts MATCH :query AND media.is_live_photo_video = 0
          AND media.source_root != '$ARCHIVE_ROOT'
        ORDER BY media.capture_time DESC
        LIMIT :limit
        """,
    )
    suspend fun search(query: String, limit: Int): List<MediaEntity>

    /** A search built at run time (one condition per word, SPEC §7.7), see `LibraryRepository.search`. */
    @RawQuery(
        observedEntities = [MediaEntity::class, TagMemberEntity::class, TagEntity::class, ContentLabelEntity::class],
    )
    suspend fun search(query: SupportSQLiteQuery): List<MediaEntity>

    /** Upserts a page, except rows of files with queued operations (server wins for everything else, iOS §5.4.5). */
    @Transaction
    suspend fun upsertExceptPending(items: List<MediaEntity>, pending: Set<Long>) {
        upsert(items.filterNot { it.fileId in pending })
    }
}

/** What was read from file headers (video durations, motion photos; SPEC §5.4, §6.4). */
@Dao
interface MediaProbeDao {
    /** For any version of these files (compare the ETag). */
    @Query("SELECT * FROM media_probe WHERE file_id IN (:fileIds)")
    suspend fun probes(fileIds: List<Long>): List<MediaProbeEntity>

    @Upsert
    suspend fun upsert(probes: List<MediaProbeEntity>)
}

/** A file whose EXIF capture time is to be read. */
data class CaptureTodo(@ColumnInfo(name = "file_id") val fileId: Long, val etag: String)

/** Capture times and offsets from the EXIF (TL-2). */
@Dao
interface MediaCaptureDao {
    /**
     * Photos whose current version's EXIF was not read yet, or read before Insights kept the camera data, newest
     * first (videos have none).
     */
    @Query(
        """
        SELECT m.file_id, m.etag FROM media m
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE (c.file_id IS NULL OR c.facts = 0) AND m.kind = 'IMAGE' AND m.is_live_photo_video = 0
        ORDER BY m.capture_time DESC
        """,
    )
    suspend fun unread(): List<CaptureTodo>

    @Query("SELECT * FROM media_capture WHERE file_id IN (:fileIds)")
    suspend fun captures(fileIds: List<Long>): List<MediaCaptureEntity>

    /**
     * The library's photos whose camera data was read, for Insights (SPEC §7.8): no videos, nothing archived; again
     * whenever a photo is read or changes.
     */
    @Query(
        """
        SELECT m.file_id, m.capture_time, c.local_time, c.capture_offset, c.camera, c.lens, c.focal_length,
            c.focal_length_35, c.aperture, c.iso, c.exposure
        FROM media m JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE c.facts = 1 AND m.kind = 'IMAGE' AND m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeInsights(): Flow<List<InsightsCaptureRow>>

    /** How many of those photos still wait for their camera data to be read. */
    @Query(
        """
        SELECT COUNT(*) FROM media m LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE (c.file_id IS NULL OR c.facts = 0) AND m.kind = 'IMAGE' AND m.is_live_photo_video = 0
            AND m.source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observeInsightsUnread(): Flow<Int>

    @Upsert
    suspend fun upsert(captures: List<MediaCaptureEntity>)

    /** Forgets what was read for the file: it is read again after the next sync. */
    @Query("DELETE FROM media_capture WHERE file_id = :fileId")
    suspend fun delete(fileId: Long)

    @Query("SELECT file_id FROM media WHERE file_id IN (:fileIds)")
    suspend fun existing(fileIds: List<Long>): List<Long>

    /** Stores the rows of files still in the index (a sync may have removed some meanwhile). */
    @Transaction
    suspend fun store(captures: List<MediaCaptureEntity>) {
        val existing = existing(captures.map { it.fileId }).toSet()
        upsert(captures.filter { it.fileId in existing })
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

    @Query("SELECT * FROM outbox WHERE album_id = :albumId AND state != 'FAILED' ORDER BY id")
    suspend fun pendingForAlbum(albumId: Long): List<OutboxEntity>

    /** The operations of one kind still to be sent, in queue order (e.g. tag changes to apply over a listing). */
    @Query("SELECT * FROM outbox WHERE kind = :kind AND state != 'FAILED' ORDER BY id")
    suspend fun pendingOfKind(kind: String): List<OutboxEntity>

    /** Files whose delete is still queued. */
    @Query("SELECT file_id FROM outbox WHERE kind = 'Delete' AND file_id IS NOT NULL AND state != 'FAILED'")
    suspend fun pendingDeleteFileIds(): List<Long>

    @Query("SELECT DISTINCT album_id FROM outbox WHERE album_id IS NOT NULL AND state != 'FAILED'")
    suspend fun pendingAlbumIds(): List<Long>

    @Query("DELETE FROM outbox WHERE album_id = :albumId")
    suspend fun deleteForAlbum(albumId: Long)

    /** Operations queued earlier for the same album (they run first: create before add, rename before delete). */
    @Query("SELECT COUNT(*) FROM outbox WHERE album_id = :albumId AND id < :id AND state != 'FAILED'")
    suspend fun earlierForAlbum(albumId: Long, id: Long): Int

    /** Operations queued earlier for the same file (they run first, iOS §5.4.5). */
    @Query("SELECT COUNT(*) FROM outbox WHERE file_id = :fileId AND id < :id AND state != 'FAILED'")
    suspend fun earlierFor(fileId: Long, id: Long): Int
}
