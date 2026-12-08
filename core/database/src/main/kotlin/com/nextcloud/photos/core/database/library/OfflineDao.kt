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

/** A file the user wants offline, with what downloading it needs. */
data class OfflineWantedRow(
    @ColumnInfo(name = "file_id") val fileId: Long,
    val path: String,
    val name: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    val kind: String,
    val size: Long,
    val etag: String,
    @ColumnInfo(name = "has_preview") val hasPreview: Boolean,
    @ColumnInfo(name = "capture_time") val captureTime: Long = 0,
)

/** An album made available offline, for Settings › Storage. */
data class OfflineAlbumRow(val id: Long, val name: String, val items: Int, val bytes: Long)

/** How much is kept offline, for Settings › Storage. */
data class OfflineTotals(
    /** Files the user made available offline that are still in the index. */
    val wanted: Int,
    /** Copies on the device, also outdated ones that are being replaced. */
    val files: Int,
    val bytes: Long,
    /** Wanted files without a current copy (not downloaded yet, or changed on the server). */
    val pending: Int,
)

/** Offline pins and the copies on the device (SPEC §7.19). */
@Suppress("TooManyFunctions") // one DAO for both tables, which are always read together
@Dao
interface OfflineDao {
    @Upsert
    suspend fun upsertPins(pins: List<OfflinePinEntity>)

    @Query("DELETE FROM offline_pin WHERE kind = :kind AND target_id IN (:targetIds)")
    suspend fun deletePins(kind: String, targetIds: List<Long>)

    @Query("SELECT COUNT(*) FROM offline_pin")
    suspend fun pinCount(): Int

    /**
     * The files to keep offline, newest first (downloaded in this order): pinned files of the index, of a folder
     * (FS-1, FS-2) or of a tag (TG-3), and the photos of pinned albums as last read from the server (an album can hold
     * files outside the timeline folders).
     */
    @Query(
        """
        SELECT m.file_id, m.path, m.name, m.mime_type, m.kind, m.size, m.etag, m.has_preview, m.capture_time
        FROM offline_pin p JOIN media m ON m.file_id = p.target_id
        WHERE p.kind = 'FILE'
        UNION
        SELECT i.file_id, i.path, i.name, i.mime_type, i.kind, i.size, i.etag, i.has_preview, i.capture_time
        FROM offline_pin p JOIN folder_item i ON i.file_id = p.target_id
        WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
        UNION
        SELECT i.file_id, i.path, i.name, i.mime_type, i.kind, i.size, i.etag, i.has_preview, i.capture_time
        FROM offline_pin p JOIN tag_item i ON i.file_id = p.target_id
        WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
          AND p.target_id NOT IN (SELECT file_id FROM folder_item)
        UNION
        SELECT i.file_id, i.path, i.name, i.mime_type, i.kind, i.size, i.etag, i.has_preview, i.capture_time
        FROM offline_pin p JOIN person_item i ON i.file_id = p.target_id
        WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
          AND p.target_id NOT IN (SELECT file_id FROM folder_item)
          AND p.target_id NOT IN (SELECT file_id FROM tag_item)
        UNION
        SELECT i.file_id, COALESCE(m.path, i.path), COALESCE(m.name, i.name), COALESCE(m.mime_type, i.mime_type),
            COALESCE(m.kind, i.kind), COALESCE(m.size, i.size), COALESCE(m.etag, i.etag),
            COALESCE(m.has_preview, i.has_preview), COALESCE(m.capture_time, i.capture_time)
        FROM offline_pin p JOIN album_item i ON i.album_id = p.target_id LEFT JOIN media m ON m.file_id = i.file_id
        WHERE p.kind = 'ALBUM' AND i.is_live_photo_video = 0
        ORDER BY capture_time DESC, file_id DESC
        """,
    )
    suspend fun wanted(): List<OfflineWantedRow>

    /**
     * Pins of files neither the index, a folder, a tag nor a person has (deleted on the server, or out of the timeline
     * folders),
     * and of albums that are gone (the album list is the server's).
     */
    @Query(
        """
        DELETE FROM offline_pin WHERE (kind = 'FILE' AND target_id NOT IN (SELECT file_id FROM media)
                AND target_id NOT IN (SELECT file_id FROM folder_item)
                AND target_id NOT IN (SELECT file_id FROM tag_item)
                AND target_id NOT IN (SELECT file_id FROM person_item))
            OR (kind = 'ALBUM' AND target_id NOT IN (SELECT id FROM album WHERE deleted = 0))
        """,
    )
    suspend fun deleteOrphanPins(): Int

    @Query("SELECT target_id FROM offline_pin WHERE kind = 'ALBUM'")
    suspend fun pinnedAlbums(): List<Long>

    /** Pinned albums whose content was never read: what they hold is not known, so no copy may be removed. */
    @Query(
        """
        SELECT COUNT(*) FROM offline_pin p JOIN album a ON a.id = p.target_id
        WHERE p.kind = 'ALBUM' AND a.content_fetched_at IS NULL
        """,
    )
    suspend fun unknownAlbums(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM offline_pin WHERE kind = 'ALBUM' AND target_id = :albumId)")
    fun observeAlbumPinned(albumId: Long): Flow<Boolean>

    /** Each pinned album with its photos and what of them is on the device (Settings › Storage). */
    @Query(
        """
        SELECT a.id, a.name, COUNT(i.file_id) AS items, COALESCE(SUM(o.bytes), 0) AS bytes
        FROM offline_pin p JOIN album a ON a.id = p.target_id
            LEFT JOIN album_item i ON i.album_id = a.id AND i.is_live_photo_video = 0
            LEFT JOIN offline_file o ON o.file_id = i.file_id
        WHERE p.kind = 'ALBUM'
        GROUP BY a.id
        ORDER BY a.name COLLATE NOCASE
        """,
    )
    fun observeAlbums(): Flow<List<OfflineAlbumRow>>

    @Query("SELECT target_id FROM offline_pin WHERE kind = 'FILE' AND target_id IN (:fileIds)")
    suspend fun pinnedFiles(fileIds: List<Long>): List<Long>

    @Query("SELECT EXISTS(SELECT 1 FROM offline_pin WHERE kind = 'FILE' AND target_id = :fileId)")
    fun observePinned(fileId: Long): Flow<Boolean>

    @Query("SELECT * FROM offline_file")
    suspend fun files(): List<OfflineFileEntity>

    @Query("SELECT * FROM offline_file WHERE file_id = :fileId")
    suspend fun file(fileId: Long): OfflineFileEntity?

    @Query("SELECT * FROM offline_file WHERE file_id = :fileId")
    fun observeFile(fileId: Long): Flow<OfflineFileEntity?>

    @Upsert
    suspend fun upsertFile(file: OfflineFileEntity)

    @Query("DELETE FROM offline_file WHERE file_id IN (:fileIds)")
    suspend fun deleteFiles(fileIds: List<Long>)

    @Query("DELETE FROM offline_pin")
    suspend fun deleteAllPins()

    @Query("DELETE FROM offline_file")
    suspend fun deleteAllFiles()

    @Transaction
    suspend fun deleteAll() {
        deleteAllPins()
        deleteAllFiles()
    }

    @Query(
        """
        WITH wanted AS (
            SELECT m.file_id, m.etag FROM offline_pin p JOIN media m ON m.file_id = p.target_id
            WHERE p.kind = 'FILE'
            UNION
            SELECT i.file_id, i.etag FROM offline_pin p JOIN folder_item i ON i.file_id = p.target_id
            WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
            UNION
            SELECT i.file_id, i.etag FROM offline_pin p JOIN tag_item i ON i.file_id = p.target_id
            WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
              AND p.target_id NOT IN (SELECT file_id FROM folder_item)
            UNION
            SELECT i.file_id, i.etag FROM offline_pin p JOIN person_item i ON i.file_id = p.target_id
            WHERE p.kind = 'FILE' AND p.target_id NOT IN (SELECT file_id FROM media)
              AND p.target_id NOT IN (SELECT file_id FROM folder_item)
              AND p.target_id NOT IN (SELECT file_id FROM tag_item)
            UNION
            SELECT i.file_id, COALESCE(m.etag, i.etag) FROM offline_pin p
                JOIN album_item i ON i.album_id = p.target_id LEFT JOIN media m ON m.file_id = i.file_id
            WHERE p.kind = 'ALBUM' AND i.is_live_photo_video = 0
        )
        SELECT
            (SELECT COUNT(DISTINCT file_id) FROM wanted) AS wanted,
            (SELECT COUNT(*) FROM offline_file) AS files,
            (SELECT COALESCE(SUM(bytes), 0) FROM offline_file) AS bytes,
            (SELECT COUNT(DISTINCT w.file_id) FROM wanted w
                LEFT JOIN offline_file o ON o.file_id = w.file_id AND o.etag = w.etag
                WHERE o.file_id IS NULL) AS pending
        """,
    )
    fun observeTotals(): Flow<OfflineTotals>
}
