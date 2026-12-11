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

/** The person id of the unassigned faces in `person_item` (PE-4; `People.UNASSIGNED_ID` of core/model). */
const val UNASSIGNED_PERSON_ID = -1L

/** The Recognize app's people (SPEC §7.9): the people and their faces with the photos, as last read. */
@Suppress("TooManyFunctions") // people and their photos are always changed together
@Dao
interface PersonDao {
    /** The people with their cover's version and size where the device knows the cover photo. */
    @Query(
        """
        SELECT p.*, COALESCE(m.etag, i.etag) AS cover_etag, COALESCE(m.width, i.width) AS cover_photo_width,
            COALESCE(m.height, i.height) AS cover_photo_height
        FROM person p LEFT JOIN media m ON m.file_id = p.cover_file_id
            LEFT JOIN person_item i ON i.person_id = p.id AND i.file_id = p.cover_file_id
            AND i.detection_id = (SELECT MIN(detection_id) FROM person_item WHERE person_id = p.id
                AND file_id = p.cover_file_id)
        ORDER BY p.count DESC, p.name COLLATE NOCASE
        """,
    )
    fun observeAll(): Flow<List<PersonRow>>

    @Query("SELECT * FROM person WHERE id = :id")
    fun observe(id: Long): Flow<PersonEntity?>

    @Query("SELECT * FROM person WHERE id = :id")
    suspend fun get(id: Long): PersonEntity?

    @Query("SELECT * FROM person WHERE name = :name LIMIT 1")
    suspend fun named(name: String): PersonEntity?

    @Query("SELECT * FROM person")
    suspend fun all(): List<PersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(people: List<PersonEntity>)

    @Query("DELETE FROM person WHERE id NOT IN (:keep)")
    suspend fun deleteExcept(keep: List<Long>)

    @Query("DELETE FROM person WHERE id = :id")
    suspend fun delete(id: Long)

    /** Faces of people who are gone; the unassigned faces ([UNASSIGNED_PERSON_ID], PE-4) belong to nobody and stay. */
    @Query(
        "DELETE FROM person_item WHERE person_id NOT IN (SELECT id FROM person) AND person_id != $UNASSIGNED_PERSON_ID",
    )
    suspend fun deleteOrphanItems()

    @Query("UPDATE person SET hidden = :hidden WHERE id = :id")
    suspend fun setHidden(id: Long, hidden: Boolean)

    @Query("UPDATE person SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE person SET content_fetched_at = :time WHERE id = :id")
    suspend fun setContentFetched(id: Long, time: Long)

    @Query("UPDATE person SET count = MAX(count + :change, 0) WHERE id = :id")
    suspend fun changeCount(id: Long, change: Int)

    /** The server's list as it is now: people it does not list any more go, with their photos. */
    @Transaction
    suspend fun replace(people: List<PersonEntity>) {
        deleteExcept(people.map { it.id })
        upsert(people)
        deleteOrphanItems()
    }

    /**
     * A person's photos for the grid (PE-3), newest first: one row per photo (a photo with two faces of the person
     * once). The index's state wins where a file is in it (favourite, capture time zone, video duration, offline).
     */
    @Query(
        """
        SELECT i.file_id AS file_id, COALESCE(m.capture_time, i.capture_time) AS capture_time, i.kind, i.mime_type,
            COALESCE(m.etag, i.etag) AS etag, i.width, i.height, COALESCE(m.favorite, i.favorite) AS favorite,
            i.live_photo_peer, i.blur_hash, i.path, i.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = i.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = i.file_id)
                AS offline_pinned
        FROM person_item i LEFT JOIN media m ON m.file_id = i.file_id
            LEFT JOIN media_probe p ON p.file_id = i.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = i.file_id AND c.etag = m.etag
        WHERE i.person_id = :personId AND i.is_live_photo_video = 0
          AND (m.source_root IS NULL OR m.source_root != '$ARCHIVE_ROOT')
        GROUP BY i.file_id
        ORDER BY capture_time DESC, file_id DESC
        """,
    )
    fun observeTimeline(personId: Long): Flow<List<TimelineRow>>

    /** Whether any face of [personId] is stored (the unassigned faces have no row that says when they were read). */
    @Query("SELECT EXISTS(SELECT 1 FROM person_item WHERE person_id = :personId)")
    fun observeHasItems(personId: Long): Flow<Boolean>

    @Query("SELECT * FROM person_item WHERE person_id = :personId")
    suspend fun itemsOf(personId: Long): List<PersonItemEntity>

    /** The faces of the person in [fileIds] ("Not this person", "Move to"). */
    @Query("SELECT * FROM person_item WHERE person_id = :personId AND file_id IN (:fileIds)")
    suspend fun faces(personId: Long, fileIds: List<Long>): List<PersonItemEntity>

    /** A person's row of each file, for files that are in neither the index, a folder, a tag nor an album. */
    @Query("SELECT * FROM person_item WHERE file_id IN (:fileIds) GROUP BY file_id")
    suspend fun anyItems(fileIds: List<Long>): List<PersonItemEntity>

    @Query("SELECT * FROM person_item WHERE file_id = :fileId LIMIT 1")
    fun observeAnyItem(fileId: Long): Flow<PersonItemEntity?>

    @Query("SELECT * FROM person_item WHERE file_id IN (:fileIds)")
    suspend fun itemsOfFiles(fileIds: List<Long>): List<PersonItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<PersonItemEntity>)

    @Query("DELETE FROM person_item WHERE person_id = :personId")
    suspend fun deleteItemsOf(personId: Long)

    @Query("DELETE FROM person_item WHERE person_id = :personId AND detection_id IN (:detectionIds)")
    suspend fun deleteFaces(personId: Long, detectionIds: List<Long>)

    @Query("DELETE FROM person_item WHERE file_id IN (:fileIds)")
    suspend fun deleteItemsOfFiles(fileIds: List<Long>)

    @Query("UPDATE person_item SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)

    /** Replaces the person's photos with what was just read. */
    @Transaction
    suspend fun replaceContent(personId: Long, items: List<PersonItemEntity>, time: Long) {
        deleteItemsOf(personId)
        upsertItems(items)
        setContentFetched(personId, time)
    }
}
