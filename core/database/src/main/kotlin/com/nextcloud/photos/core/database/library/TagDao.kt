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

/** System tags (SPEC §7.10): the tags, who has them, and the photos of a tag as last read. */
@Suppress("TooManyFunctions") // tags, memberships and a tag's photos are always changed together
@Dao
interface TagDao {
    /**
     * The tags on the user's photos for the Tags view (TG-1): the ones the server counts, and the ones given on this
     * device since; visible ones only (admins also see invisible tags).
     */
    @Query(
        """
        SELECT t.*, COALESCE(m.etag, i.etag) AS cover_etag,
            (SELECT COUNT(*) FROM media_tag mt WHERE mt.tag_id = t.id) AS member_count
        FROM tag t LEFT JOIN media m ON m.file_id = t.cover_file_id
            LEFT JOIN tag_item i ON i.tag_id = t.id AND i.file_id = t.cover_file_id
        WHERE t.user_visible = 1
          AND (t.count > 0 OR EXISTS(
            SELECT 1 FROM media_tag mt JOIN media md ON md.file_id = mt.file_id WHERE mt.tag_id = t.id))
        ORDER BY t.name COLLATE NOCASE, t.name
        """,
    )
    fun observeInUse(): Flow<List<TagRow>>

    @Query(
        """
        SELECT t.*, NULL AS cover_etag, (SELECT COUNT(*) FROM media_tag mt WHERE mt.tag_id = t.id) AS member_count
        FROM tag t WHERE t.id = :id
        """,
    )
    fun observe(id: Long): Flow<TagRow?>

    @Query("SELECT * FROM tag WHERE id = :id")
    suspend fun get(id: Long): TagEntity?

    @Query("SELECT * FROM tag ORDER BY name COLLATE NOCASE, name")
    suspend fun all(): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tags: List<TagEntity>)

    /** Tags the server does not count any more are on no image now. */
    @Query("UPDATE tag SET count = NULL, cover_file_id = NULL WHERE id NOT IN (:keep)")
    suspend fun clearCountsExcept(keep: List<Long>)

    @Query("UPDATE tag SET members_count = -1 WHERE id = :id")
    suspend fun invalidateMembers(id: Long)

    @Query("UPDATE tag SET members_count = :count, members_read_at = :time WHERE id = :id")
    suspend fun setMembersRead(id: Long, count: Int, time: Long)

    @Query("UPDATE tag SET content_fetched_at = :time WHERE id = :id")
    suspend fun setContentFetched(id: Long, time: Long)

    @Query("DELETE FROM tag WHERE id = :id")
    suspend fun delete(id: Long)

    /** Forgets tags that were deleted on the server, with their memberships and photos. */
    @Query("DELETE FROM tag WHERE id NOT IN (:keep)")
    suspend fun deleteExcept(keep: List<Long>)

    @Query("DELETE FROM media_tag WHERE tag_id NOT IN (SELECT id FROM tag)")
    suspend fun deleteOrphanMembers()

    @Query("DELETE FROM tag_item WHERE tag_id NOT IN (SELECT id FROM tag)")
    suspend fun deleteOrphanItems()

    /** The tags of a file, by name. */
    @Query(
        """
        SELECT t.* FROM tag t JOIN media_tag mt ON mt.tag_id = t.id
        WHERE mt.file_id = :fileId AND t.user_visible = 1
        ORDER BY t.name COLLATE NOCASE, t.name
        """,
    )
    fun observeTagsOf(fileId: Long): Flow<List<TagEntity>>

    @Query("SELECT * FROM media_tag WHERE file_id IN (:fileIds)")
    suspend fun membersOf(fileIds: List<Long>): List<TagMemberEntity>

    /**
     * Who has one of the tags named [names] (any case; the ratings and flags of SPEC §7.8, as iOS `CullingStore`):
     * small, only files someone rated or flagged.
     */
    @Query(
        """
        SELECT mt.file_id AS file_id, t.name AS name FROM media_tag mt JOIN tag t ON t.id = mt.tag_id
        WHERE t.name COLLATE NOCASE IN (:names)
        """,
    )
    fun observeNamedMembers(names: List<String>): Flow<List<NamedMember>>

    /** The tags named [names] (any case) that the files [fileIds] have, as the server names them. */
    @Query(
        """
        SELECT mt.file_id AS file_id, t.name AS name FROM media_tag mt JOIN tag t ON t.id = mt.tag_id
        WHERE mt.file_id IN (:fileIds) AND t.name COLLATE NOCASE IN (:names)
        """,
    )
    suspend fun namedMembersOf(fileIds: List<Long>, names: List<String>): List<NamedMember>

    /** The tags named [names] (any case), oldest first. */
    @Query("SELECT * FROM tag WHERE name COLLATE NOCASE IN (:names) ORDER BY id")
    suspend fun named(names: List<String>): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMembers(members: List<TagMemberEntity>)

    @Query("DELETE FROM media_tag WHERE tag_id = :tagId AND file_id = :fileId")
    suspend fun removeMember(tagId: Long, fileId: Long)

    @Query("DELETE FROM media_tag WHERE tag_id = :tagId")
    suspend fun removeMembersOfTag(tagId: Long)

    @Query("DELETE FROM media_tag WHERE file_id = :fileId")
    suspend fun removeMembersOfFile(fileId: Long)

    /** Replaces who has the tag [tagId] with [fileIds]. */
    @Transaction
    suspend fun setMembers(tagId: Long, fileIds: Collection<Long>) {
        removeMembersOfTag(tagId)
        addMembers(fileIds.map { TagMemberEntity(tagId, it) })
    }

    /** Replaces the tags of the file [fileId] with [tagIds]. */
    @Transaction
    suspend fun setTagsOf(fileId: Long, tagIds: Collection<Long>) {
        removeMembersOfFile(fileId)
        addMembers(tagIds.map { TagMemberEntity(it, fileId) })
    }

    /**
     * The tag's photos for the grid (TG-3), newest first: the ones read with the tag's photos, and the timeline's
     * photos that have it but were not read with them (given on this device, or the tag was never opened). The index's
     * state wins where a file is in it (favourite, capture time zone, video duration, offline).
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
        FROM tag_item i LEFT JOIN media m ON m.file_id = i.file_id
            LEFT JOIN media_probe p ON p.file_id = i.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = i.file_id AND c.etag = m.etag
        WHERE i.tag_id = :tagId AND i.is_live_photo_video = 0
          AND EXISTS(SELECT 1 FROM media_tag mt WHERE mt.tag_id = :tagId AND mt.file_id = i.file_id)
          AND (m.source_root IS NULL OR m.source_root != '$ARCHIVE_ROOT')
        UNION ALL
        SELECT m.file_id AS file_id, m.capture_time, m.kind, m.mime_type, m.etag, m.width, m.height, m.favorite,
            m.live_photo_peer, m.blur_hash, m.path, m.has_preview, p.duration_ms, p.motion_length,
            c.local_time, c.capture_offset,
            EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = m.file_id) AS available_offline,
            EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = m.file_id)
                AS offline_pinned
        FROM media_tag mt JOIN media m ON m.file_id = mt.file_id
            LEFT JOIN media_probe p ON p.file_id = m.file_id AND p.etag = m.etag
            LEFT JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE mt.tag_id = :tagId AND m.is_live_photo_video = 0 AND m.source_root != '$ARCHIVE_ROOT'
          AND NOT EXISTS(SELECT 1 FROM tag_item i WHERE i.tag_id = :tagId AND i.file_id = m.file_id)
        ORDER BY capture_time DESC, file_id DESC
        """,
    )
    fun observeTimeline(tagId: Long): Flow<List<TimelineRow>>

    /** A tag's row of each file, for files that are in neither the index, a folder nor an album. */
    @Query("SELECT * FROM tag_item WHERE file_id IN (:fileIds) GROUP BY file_id")
    suspend fun anyItems(fileIds: List<Long>): List<TagItemEntity>

    @Query("SELECT * FROM tag_item WHERE file_id = :fileId LIMIT 1")
    fun observeAnyItem(fileId: Long): Flow<TagItemEntity?>

    @Query("SELECT * FROM tag_item WHERE file_id IN (:fileIds)")
    suspend fun itemsOfFiles(fileIds: List<Long>): List<TagItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<TagItemEntity>)

    @Query("DELETE FROM tag_item WHERE tag_id = :tagId")
    suspend fun deleteItemsOfTag(tagId: Long)

    @Query("SELECT * FROM tag_item WHERE tag_id = :tagId AND file_id = :fileId")
    suspend fun item(tagId: Long, fileId: Long): TagItemEntity?

    @Query("DELETE FROM tag_item WHERE tag_id = :tagId AND file_id = :fileId")
    suspend fun deleteItem(tagId: Long, fileId: Long)

    @Query("DELETE FROM tag_item WHERE file_id IN (:fileIds)")
    suspend fun deleteItemsOfFiles(fileIds: List<Long>)

    @Query("UPDATE tag_item SET favorite = :favorite WHERE file_id IN (:fileIds)")
    suspend fun setFavorite(fileIds: List<Long>, favorite: Boolean)

    /** Replaces the tag's photos and who has it with what was just read. */
    @Transaction
    suspend fun replaceContent(tagId: Long, members: Collection<Long>, items: List<TagItemEntity>, time: Long) {
        setMembers(tagId, members)
        deleteItemsOfTag(tagId)
        upsertItems(items)
        setContentFetched(tagId, time)
    }
}
