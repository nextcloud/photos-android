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
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** The Folders and "Shared with you" views (FS-1, FS-2): folders as last read, and their photos. */
@Suppress("TooManyFunctions") // one DAO for folders and their photos, which are always read together
@Dao
interface FolderDao {
    @Query("SELECT * FROM folder WHERE view = :view AND path = :path")
    fun observe(view: String, path: String): Flow<FolderEntity?>

    @Query("SELECT * FROM folder WHERE view = :view AND path = :path")
    suspend fun get(view: String, path: String): FolderEntity?

    /** The subfolders of [parent] by name, as the server listed them last. */
    @Query("SELECT * FROM folder WHERE view = :view AND parent = :parent ORDER BY name COLLATE NOCASE, name")
    fun observeChildren(view: String, parent: String): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folder WHERE view = :view AND parent = :parent")
    suspend fun children(view: String, parent: String): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folders: List<FolderEntity>)

    @Query("DELETE FROM folder WHERE view = :view AND parent = :parent AND path NOT IN (:keep)")
    suspend fun deleteChildrenExcept(view: String, parent: String, keep: List<String>)

    @Query("UPDATE folder SET previews = :previews, previews_etag = :etag WHERE view = :view AND path = :path")
    suspend fun setPreviews(view: String, path: String, previews: String, etag: String?)

    /**
     * The folder's photos for the grid, newest first, with the index's state where the file is in it as well
     * (favourite, capture time zone, video duration, offline).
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
        FROM folder_item i LEFT JOIN media m ON m.file_id = i.file_id
            LEFT JOIN media_probe p ON p.file_id = i.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = i.file_id AND c.etag = m.etag
        WHERE i.folder = :folder AND i.is_live_photo_video = 0
        ORDER BY capture_time DESC, i.file_id DESC
        """,
    )
    fun observeTimeline(folder: String): Flow<List<TimelineRow>>

    /** The folder's rows of each file, for files that are neither in the index nor in an album. */
    @Query("SELECT * FROM folder_item WHERE file_id IN (:fileIds) GROUP BY file_id")
    suspend fun anyItems(fileIds: List<Long>): List<FolderItemEntity>

    @Query("SELECT * FROM folder_item WHERE file_id = :fileId LIMIT 1")
    fun observeAnyItem(fileId: Long): Flow<FolderItemEntity?>

    @Query("SELECT * FROM folder_item WHERE file_id IN (:fileIds)")
    suspend fun itemsOfFiles(fileIds: List<Long>): List<FolderItemEntity>

    @Query("SELECT file_id FROM folder_item WHERE folder = :folder")
    suspend fun fileIds(folder: String): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<FolderItemEntity>)

    @Query("DELETE FROM folder_item WHERE folder = :folder")
    suspend fun deleteItems(folder: String)

    @Query("DELETE FROM folder_item WHERE file_id IN (:fileIds)")
    suspend fun deleteItemsOfFiles(fileIds: List<Long>)

    @Query("UPDATE folder_item SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)

    /** Replaces what is known of [folder] (its row, its subfolders and its photos) with a listing just read. */
    @Transaction
    suspend fun replace(folder: FolderEntity, subfolders: List<FolderEntity>, items: List<FolderItemEntity>) {
        upsert(listOf(folder))
        deleteChildrenExcept(folder.view, folder.path, subfolders.map { it.path })
        upsert(subfolders)
        deleteItems(folder.path)
        upsertItems(items)
    }
}
