/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Albums and their content (SPEC §7.5). */
@Dao
interface AlbumDao {
    /**
     * The albums (the screen sorts them, AL-1). The count is that of the content once it was read (it has queued
     * changes applied), else the server's. The cover (AL-7) is the first of: the one chosen in the covers file, the
     * server's `nc:cover`, its `last-photo`, the album's newest photo, that is still in the album; before the content
     * was read, the chosen one or the server's.
     */
    @Query(
        """
        SELECT a.id, a.name, a.remote_name, a.location, a.description, a.last_modified, a.owner, a.owner_name,
            a.collaborators, a.filters,
            CASE WHEN a.content_fetched_at IS NULL
                THEN MAX(a.item_count, (SELECT COUNT(*) FROM album_item i WHERE i.album_id = a.id))
                ELSE (SELECT COUNT(*) FROM album_item i WHERE i.album_id = a.id) END AS item_count,
            a.date_start, a.date_end,
            COALESCE(c.file_id, a.chosen_cover, a.server_cover, a.last_photo) AS cover_file_id,
            COALESCE(m.etag, c.etag) AS cover_etag,
            COALESCE(m.blur_hash, c.blur_hash) AS cover_blur_hash,
            COALESCE(COALESCE(c.file_id, a.chosen_cover, a.server_cover, a.last_photo)
                IN (a.chosen_cover, a.server_cover), 0) AS cover_chosen,
            (SELECT COUNT(*) FROM outbox o WHERE o.album_id = a.id AND o.state != 'FAILED') AS pending,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'ALBUM' AND op.target_id = a.id) AS offline
        FROM album a
            LEFT JOIN album_item c ON c.album_id = a.id AND c.file_id = COALESCE(
                (SELECT i.file_id FROM album_item i WHERE i.album_id = a.id AND i.file_id = a.chosen_cover),
                (SELECT i.file_id FROM album_item i WHERE i.album_id = a.id AND i.file_id = a.server_cover),
                (SELECT i.file_id FROM album_item i WHERE i.album_id = a.id AND i.file_id = a.last_photo),
                (SELECT i.file_id FROM album_item i WHERE i.album_id = a.id ORDER BY i.capture_time DESC LIMIT 1))
            LEFT JOIN media m ON m.file_id = COALESCE(c.file_id, a.chosen_cover, a.server_cover, a.last_photo)
        WHERE a.deleted = 0
        ORDER BY a.date_end IS NOT NULL, a.date_end DESC, a.name COLLATE NOCASE
        """,
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun get(id: Long): AlbumEntity?

    @Query("SELECT * FROM album WHERE id = :id")
    fun observe(id: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM album")
    suspend fun all(): List<AlbumEntity>

    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("DELETE FROM album WHERE id = :id")
    suspend fun delete(id: Long)

    /** Sets the covers chosen in the shared covers file, by album name (AL-7); albums not in [covers] have none. */
    @Query("UPDATE album SET chosen_cover = NULL WHERE chosen_cover IS NOT NULL")
    suspend fun clearChosenCovers()

    @Query("UPDATE album SET chosen_cover = :cover WHERE name = :name AND owner IS NULL")
    suspend fun setChosenCover(name: String, cover: Long)

    /** Other rows of the server's own album [remoteName] (listed while this one's create was queued). */
    @Query("DELETE FROM album WHERE remote_name = :remoteName AND id != :keep AND owner IS NULL")
    suspend fun deleteOthers(remoteName: String, keep: Long)

    /** Who the own album [remoteName] is shared with (SH-1, SH-2), as JSON ([AlbumEntity.collaborators]). */
    @Query("UPDATE album SET collaborators = :collaborators WHERE remote_name = :remoteName AND owner IS NULL")
    suspend fun setCollaborators(remoteName: String, collaborators: String)
}

/** The photos and videos of albums (SPEC §7.5). */
@Dao
@Suppress("TooManyFunctions") // an album's photos are read for the grid, the viewer, sharing and search
interface AlbumItemDao {
    /**
     * The album's photos for the grid, newest first, with the index's state where the file is in it (favourite,
     * video duration, motion photo, capture time zone).
     */
    @Query(
        """
        SELECT i.file_id, COALESCE(m.capture_time, i.capture_time) AS capture_time, i.kind, i.mime_type,
            COALESCE(m.etag, i.etag) AS etag, i.width, i.height, COALESCE(m.favorite, i.favorite) AS favorite,
            i.live_photo_peer, i.blur_hash, i.path, i.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = i.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = i.file_id)
                AS offline_pinned
        FROM album_item i LEFT JOIN media m ON m.file_id = i.file_id
            LEFT JOIN media_probe p ON p.file_id = i.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = i.file_id AND c.etag = m.etag
        WHERE i.album_id = :albumId AND i.is_live_photo_video = 0
        ORDER BY capture_time DESC, i.file_id DESC
        """,
    )
    fun observeTimeline(albumId: Long): Flow<List<TimelineRow>>

    @Query("SELECT file_id FROM album_item WHERE album_id = :albumId")
    suspend fun fileIds(albumId: Long): List<Long>

    /**
     * The album members that are not in the index (others' photos in shared albums, own photos outside the timeline
     * folders), once each with the titles and ids of their albums, for search (SR-3, as iOS `albumOnlyMatches`).
     */
    @Query(
        """
        SELECT i.file_id, MAX(i.capture_time) AS capture_time, i.kind, i.mime_type, i.etag, i.width, i.height,
            MAX(i.favorite) AS favorite, i.live_photo_peer, i.blur_hash, i.path, i.has_preview,
            NULL AS duration_ms, NULL AS motion_length, NULL AS local_time, NULL AS capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = i.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = i.file_id)
                AS offline_pinned,
            i.name, i.place, group_concat(a.name, char(31)) AS titles, group_concat(a.id) AS album_ids
        FROM album_item i JOIN album a ON a.id = i.album_id
        WHERE a.deleted = 0 AND i.is_live_photo_video = 0 AND i.path NOT LIKE '$ARCHIVE_ROOT/%'
            AND i.file_id NOT IN (SELECT file_id FROM media)
        GROUP BY i.file_id
        """,
    )
    fun observeAlbumOnly(): Flow<List<AlbumOnlyRow>>

    @Query("SELECT * FROM album_item WHERE album_id = :albumId AND file_id IN (:fileIds)")
    suspend fun items(albumId: Long, fileIds: List<Long>): List<AlbumItemEntity>

    /** How many photos each album holds here, queued adds included (SH-9). */
    @Query("SELECT album_id, COUNT(*) AS count FROM album_item GROUP BY album_id")
    suspend fun counts(): List<AlbumItemCount>

    /** How many of the album's photos its smart filters pulled in (AL-6). */
    @Query("SELECT COUNT(*) FROM album_item WHERE album_id = :albumId AND origin = 'filters'")
    fun observeFilteredCount(albumId: Long): Flow<Int>

    /** Any album's row of each file, for files that are not in the index. */
    @Query("SELECT * FROM album_item WHERE file_id IN (:fileIds) GROUP BY file_id")
    suspend fun anyItems(fileIds: List<Long>): List<AlbumItemEntity>

    @Query("SELECT * FROM album_item WHERE file_id = :fileId LIMIT 1")
    fun observeAnyItem(fileId: Long): Flow<AlbumItemEntity?>

    @Query("SELECT * FROM album_item WHERE file_id IN (:fileIds)")
    suspend fun itemsOfFiles(fileIds: List<Long>): List<AlbumItemEntity>

    /** Which of [fileIds] are in an album the app knows (at most 500 at a time). */
    @Query("SELECT DISTINCT file_id FROM album_item WHERE file_id IN (:fileIds)")
    suspend fun albumFileIds(fileIds: List<Long>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<AlbumItemEntity>)

    @Query("DELETE FROM album_item WHERE album_id = :albumId AND file_id IN (:fileIds)")
    suspend fun deleteItems(albumId: Long, fileIds: List<Long>)

    @Query("DELETE FROM album_item WHERE album_id = :albumId")
    suspend fun deleteItems(albumId: Long)

    /** A deleted file leaves every album (the server does the same). */
    @Query("DELETE FROM album_item WHERE file_id IN (:fileIds)")
    suspend fun deleteItemsOfFiles(fileIds: List<Long>)

    @Query("UPDATE album_item SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)
}

/** An album's number of photos here. */
data class AlbumItemCount(@androidx.room.ColumnInfo(name = "album_id") val albumId: Long, val count: Int)
