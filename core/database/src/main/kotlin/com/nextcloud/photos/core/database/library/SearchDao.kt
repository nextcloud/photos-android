/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.library

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** Something the search can suggest by name (SR-1): a person, a tag or an album. */
data class SearchNameRow(val id: Long, val name: String)

/** How many photos and videos a year of the library has (the command palette's years). */
data class YearCountRow(val year: Int, val count: Int)

/** Search over the library index (SPEC §7.7, SR-1…SR-3): the suggestions' names and the results of chips. */
@Dao
interface SearchDao {
    /** The places and countries of the timeline's photos (not the archive). */
    @Query(
        """
        SELECT place FROM media WHERE place IS NOT NULL AND place != '' AND source_root != '$ARCHIVE_ROOT'
        UNION
        SELECT place_country FROM media
        WHERE place_country IS NOT NULL AND place_country != '' AND source_root != '$ARCHIVE_ROOT'
        """,
    )
    fun observePlaces(): Flow<List<String>>

    /** People with a name, not hidden on this device. */
    @Query("SELECT id, name FROM person WHERE hidden = 0 ORDER BY count DESC, name COLLATE NOCASE")
    fun observePeople(): Flow<List<SearchNameRow>>

    /** Visible tags the user's photos have (as the Tags list, TG-1). */
    @Query(
        """
        SELECT t.id, t.name FROM tag t
        WHERE t.user_visible = 1
          AND (t.count > 0 OR EXISTS(SELECT 1 FROM media_tag mt JOIN media m ON m.file_id = mt.file_id
              WHERE mt.tag_id = t.id))
        ORDER BY t.name COLLATE NOCASE
        """,
    )
    fun observeTags(): Flow<List<SearchNameRow>>

    /**
     * The cameras the library's current photos were taken with (the names Insights shows), most used first (as iOS,
     * iOS SPEC §22.3).
     */
    @Query(
        """
        SELECT c.camera FROM media m JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE c.facts = 1 AND c.camera IS NOT NULL AND c.camera != '' AND m.source_root != '$ARCHIVE_ROOT'
            AND m.is_live_photo_video = 0
        GROUP BY c.camera ORDER BY COUNT(*) DESC, c.camera COLLATE NOCASE
        """,
    )
    fun observeCameras(): Flow<List<String>>

    /** The lenses, most used first. */
    @Query(
        """
        SELECT c.lens FROM media m JOIN media_capture c ON c.file_id = m.file_id AND c.etag = m.etag
        WHERE c.facts = 1 AND c.lens IS NOT NULL AND c.lens != '' AND m.source_root != '$ARCHIVE_ROOT'
            AND m.is_live_photo_video = 0
        GROUP BY c.lens ORDER BY COUNT(*) DESC, c.lens COLLATE NOCASE
        """,
    )
    fun observeLenses(): Flow<List<String>>

    /** Own and shared albums. */
    @Query("SELECT id, name FROM album WHERE deleted = 0 ORDER BY name COLLATE NOCASE")
    fun observeAlbums(): Flow<List<SearchNameRow>>

    /**
     * The years of the timeline (not the archive), newest first, with their counts; [offsetSeconds] is the device's
     * offset from UTC at the turn of the year.
     */
    @Query(
        """
        SELECT CAST(strftime('%Y', capture_time + :offsetSeconds, 'unixepoch') AS INTEGER) AS year,
               COUNT(*) AS count
        FROM media WHERE is_live_photo_video = 0 AND source_root != '$ARCHIVE_ROOT'
        GROUP BY year ORDER BY year DESC
        """,
    )
    fun observeYears(offsetSeconds: Long): Flow<List<YearCountRow>>

    /** A search built from chips or a smart album's rule at run time, see `LibraryRepository.searchTimeline`. */
    @RawQuery(
        observedEntities = [
            MediaEntity::class, MediaProbeEntity::class, MediaCaptureEntity::class, TagMemberEntity::class,
            TagEntity::class, PersonEntity::class, PersonItemEntity::class, AlbumEntity::class, AlbumItemEntity::class,
            OfflineFileEntity::class,
            OfflinePinEntity::class,
            ContentLabelEntity::class,
        ],
    )
    fun observeTimeline(query: SupportSQLiteQuery): Flow<List<TimelineRow>>
}
