/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.sqlite.db.SimpleSQLiteQuery
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.SearchFilter
import java.time.ZoneId

/**
 * The SQL of a search (SR-2, as iOS `SearchEvaluator`): AND between kinds of chips, OR within a kind, one query
 * over the full-text index and indexed columns of the timeline's files (not the archive), newest first.
 */
internal object SearchSql {
    private val wordSeparator = Regex("\\s+")

    /**
     * One word: the start of a word in the indexed text (name, folder, place, country, caption), of a word of one of
     * the file's visible tags (SR-3), of a label or the text this device recognised in the photo (SR-7, `ml_label`,
     * whose rowid is the file id), or of the title of an own or shared album it is in (SR-3, as iOS `SearchAlbums`).
     */
    const val WORD = "(media.rowid IN (SELECT rowid FROM media_fts WHERE media_fts MATCH ?) " +
        "OR media.file_id IN (SELECT mt.file_id FROM media_tag mt JOIN tag t ON t.id = mt.tag_id " +
        "WHERE t.user_visible = 1 AND (t.name LIKE ? OR t.name LIKE ?)) " +
        "OR media.file_id IN (SELECT rowid FROM ml_label_fts WHERE ml_label_fts MATCH ?) " +
        "OR media.file_id IN (SELECT ai.file_id FROM album_item ai JOIN album a ON a.id = ai.album_id " +
        "WHERE a.deleted = 0 AND (a.name LIKE ? OR a.name LIKE ?)))"

    /** The timeline's columns of `media` (as `TimelineRow`), for the WHERE that follows. */
    const val TIMELINE_SELECT = "SELECT media.file_id, media.capture_time, media.kind, media.mime_type, media.etag, " +
        "media.width, media.height, media.favorite, media.live_photo_peer, media.blur_hash, media.path, " +
        "media.has_preview, p.duration_ms, p.motion_length, c.local_time, c.capture_offset, " +
        "EXISTS(SELECT 1 FROM offline_file o WHERE o.file_id = media.file_id) AS available_offline, " +
        "EXISTS(SELECT 1 FROM offline_pin op WHERE op.kind = 'FILE' AND op.target_id = media.file_id) " +
        "AS offline_pinned FROM media LEFT JOIN media_probe p ON p.file_id = media.file_id AND p.etag = media.etag " +
        "LEFT JOIN media_capture c ON c.file_id = media.file_id AND c.etag = media.etag"

    /** The words of [text] as FTS prefixes; punctuation is dropped, so typed quotes or stars cannot break the query. */
    fun words(text: String): List<String> =
        text.split(wordSeparator).map { it.filter(Char::isLetterOrDigit) }.filter { it.isNotEmpty() }

    /** Every word of [text] (empty: null, nothing to match). */
    fun textCondition(text: String, args: MutableList<Any>): String? {
        val words = words(text)
        if (words.isEmpty()) return null
        return words.joinToString(" AND ", "(", ")") { word ->
            args += "$word*"
            args += "$word%"
            args += "% $word%"
            args += "$word*"
            args += "$word%"
            args += "% $word%"
            WORD
        }
    }

    /** The timeline rows of the files the chips find; null when they cannot find anything (only blank words). */
    fun timeline(filters: List<SearchFilter>, zone: ZoneId): SimpleSQLiteQuery? {
        val args = mutableListOf<Any>()
        val conditions = mutableListOf<String>()
        val byKind = filters.groupBy { it::class }
        for ((_, chips) in byKind) {
            val alternatives = chips.mapNotNull { condition(it, zone, args) }
            if (alternatives.isEmpty()) return null
            conditions += alternatives.joinToString(" OR ", "(", ")")
        }
        val where = conditions.joinToString("") { " AND $it" }
        val sql = """
            $TIMELINE_SELECT
            WHERE media.is_live_photo_video = 0 AND media.source_root != '$ARCHIVE_ROOT'$where
            ORDER BY media.capture_time DESC, media.file_id DESC
        """.trimIndent()
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun condition(filter: SearchFilter, zone: ZoneId, args: MutableList<Any>): String? = when (filter) {
        is SearchFilter.Text -> textCondition(filter.text, args)

        is SearchFilter.Place -> {
            args += filter.name
            args += filter.name
            "(media.place = ? COLLATE NOCASE OR media.place_country = ? COLLATE NOCASE)"
        }

        is SearchFilter.Person -> {
            args += filter.id
            "media.file_id IN (SELECT file_id FROM person_item WHERE person_id = ?)"
        }

        is SearchFilter.Tag -> {
            args += filter.id
            "media.file_id IN (SELECT file_id FROM media_tag WHERE tag_id = ?)"
        }

        is SearchFilter.Album -> {
            args += filter.id
            "media.file_id IN (SELECT file_id FROM album_item WHERE album_id = ?)"
        }

        is SearchFilter.DateRange -> {
            // The index keeps capture times in seconds.
            args += filter.start.atStartOfDay(zone).toEpochSecond()
            args += filter.endExclusive.atStartOfDay(zone).toEpochSecond()
            "(media.capture_time >= ? AND media.capture_time < ?)"
        }

        SearchFilter.Favorites -> "media.favorite = 1"

        SearchFilter.Videos -> "media.kind = 'VIDEO'"

        SearchFilter.Photos -> "media.kind = 'IMAGE'"

        is SearchFilter.Rating -> CullingSql.condition(CullingFilter.Rating(filter.stars), args)

        // The camera data Insights reads (iOS `photoExif`, iOS SPEC §22.3), by the names Insights shows.
        is SearchFilter.Camera -> {
            args += filter.name
            "(c.facts = 1 AND c.camera = ?)"
        }

        is SearchFilter.Lens -> {
            args += filter.name
            "(c.facts = 1 AND c.lens = ?)"
        }
    }
}
