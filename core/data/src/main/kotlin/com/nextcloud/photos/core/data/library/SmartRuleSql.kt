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
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule

/**
 * The SQL of a smart album's rule (SR-5, as iOS `SmartRuleEvaluator`) over the timeline's files (not the archive), in
 * the album's order and up to its limit. Names compare case-insensitively; ratings and flags use the copied rating
 * tags (SPEC §7.8); camera conditions the camera data Insights reads (`media_capture`, iOS `photoExif`), which
 * photos not read yet do not have (no match, also under "not"); conditions of a newer version match nothing.
 */
internal object SmartRuleSql {
    private const val MILLIS = 1000.0
    private const val DAY_MS = 86_400_000L
    private const val PANORAMA_WIDE = 2.5
    private const val PANORAMA_TALL = 0.4
    private val rawExtensions =
        listOf("dng", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2", "pef", "srw", "x3f", "raw")

    fun timeline(album: SmartAlbum, nowMillis: Long): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val where = condition(album.rule, nowMillis, args)
        val order = if (album.newestFirst) "DESC" else "ASC"
        val limit = album.limit?.let {
            args += it
            " LIMIT ?"
        }.orEmpty()
        val sql = """
            ${SearchSql.TIMELINE_SELECT}
            WHERE media.is_live_photo_video = 0 AND media.source_root != '$ARCHIVE_ROOT' AND $where
            ORDER BY media.capture_time $order, media.file_id $order$limit
        """.trimIndent()
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun condition(rule: SmartRule, nowMillis: Long, args: MutableList<Any>): String = when (rule) {
        is SmartRule.All -> if (rule.rules.isEmpty()) {
            "1"
        } else {
            rule.rules.joinToString(" AND ", "(", ")") { condition(it, nowMillis, args) }
        }

        is SmartRule.AnyOf -> if (rule.rules.isEmpty()) {
            "0"
        } else {
            rule.rules.joinToString(" OR ", "(", ")") { condition(it, nowMillis, args) }
        }

        is SmartRule.Not -> "NOT ${condition(rule.rule, nowMillis, args)}"

        is SmartRule.Condition -> condition(rule.condition, nowMillis, args)
    }

    @Suppress("CyclomaticComplexMethod") // one branch per kind of condition
    private fun condition(
        condition: SmartCondition,
        nowMillis: Long,
        args: MutableList<Any>,
    ): String = when (condition) {
        is SmartCondition.Person -> {
            args += condition.name.trim()
            "media.file_id IN (SELECT i.file_id FROM person_item i JOIN person pe ON pe.id = i.person_id " +
                "WHERE pe.name = ? COLLATE NOCASE)"
        }

        is SmartCondition.Place -> {
            args += condition.name.trim()
            args += condition.name.trim()
            "(media.place = ? COLLATE NOCASE OR media.place_country = ? COLLATE NOCASE)"
        }

        is SmartCondition.Tag -> {
            args += condition.name.trim()
            "media.file_id IN (SELECT mt.file_id FROM media_tag mt JOIN tag t ON t.id = mt.tag_id " +
                "WHERE t.name = ? COLLATE NOCASE)"
        }

        is SmartCondition.Album -> {
            args += condition.name.trim()
            "media.file_id IN (SELECT ai.file_id FROM album_item ai JOIN album a ON a.id = ai.album_id " +
                "WHERE a.deleted = 0 AND a.name = ? COLLATE NOCASE)"
        }

        is SmartCondition.MediaType -> mediaType(condition.type)

        SmartCondition.Favorite -> "media.favorite = 1"

        is SmartCondition.DateRange -> {
            // Both in seconds, as the index keeps capture times.
            args += condition.start.toLong()
            args += condition.end.toLong()
            "(media.capture_time >= ? AND media.capture_time < ?)"
        }

        is SmartCondition.WithinLastDays -> {
            args += (nowMillis - condition.days * DAY_MS) / MILLIS.toLong()
            "media.capture_time >= ?"
        }

        is SmartCondition.OlderThanDays -> {
            args += (nowMillis - condition.days * DAY_MS) / MILLIS.toLong()
            "media.capture_time < ?"
        }

        is SmartCondition.Folder -> folder(condition.path, args)

        is SmartCondition.Name -> contains(listOf("media.name"), condition.text, args)

        is SmartCondition.Text -> contains(
            listOf("media.name", "media.place", "media.place_country", "media.caption", "media.path"),
            condition.text,
            args,
        )

        is SmartCondition.Rating -> CullingSql.condition(CullingFilter.Rating(condition.min), args) ?: "1"

        is SmartCondition.Flag -> CullingSql.condition(
            when (condition.flag) {
                CullingFlag.PICK -> CullingFilter.Picks
                CullingFlag.REJECT -> CullingFilter.Rejected
                CullingFlag.NONE -> CullingFilter.Unflagged
            },
            args,
        ) ?: "1"

        // As iOS: the camera's name ("Nikon D700", made of make and model) or the lens contains the text.
        is SmartCondition.Camera -> known(contains(listOf("c.camera"), condition.text, args))

        is SmartCondition.Lens -> known(contains(listOf("c.lens"), condition.text, args))

        is SmartCondition.FocalLength -> known(between("c.focal_length", condition.min, condition.max, args))

        is SmartCondition.Aperture -> known(between("c.aperture", condition.min, condition.max, args))

        is SmartCondition.Iso -> known(between("c.iso", condition.min, condition.max, args))

        is SmartCondition.Unsupported -> "0"
    }

    /** A camera condition is false, not unknown, for photos without camera data, so that "not" finds them as iOS. */
    private fun known(condition: String) = "COALESCE(c.facts = 1 AND $condition, 0)"

    /** Inclusive bounds, either may be open; none: every photo with the value. */
    private fun between(column: String, min: Double?, max: Double?, args: MutableList<Any>): String {
        val parts = mutableListOf("$column IS NOT NULL")
        min?.let {
            args += it
            parts += "$column >= ?"
        }
        max?.let {
            args += it
            parts += "$column <= ?"
        }
        return parts.joinToString(" AND ", "(", ")")
    }

    private fun mediaType(type: String): String = when (type) {
        "photo" -> "media.kind = 'IMAGE'"

        "video" -> "media.kind = 'VIDEO'"

        "livePhoto" -> "media.live_photo_peer IS NOT NULL"

        "raw" -> rawExtensions.joinToString(" OR ", "(media.mime_type = 'image/x-dcraw' OR ", ")") {
            "LOWER(media.name) LIKE '%.$it'"
        }

        "panorama" ->
            "(media.kind = 'IMAGE' AND media.width > 0 AND media.height > 0 AND " +
                "(media.width * 1.0 / media.height >= $PANORAMA_WIDE " +
                "OR media.width * 1.0 / media.height <= $PANORAMA_TALL))"

        "screenshot" ->
            "(media.kind = 'IMAGE' AND (LOWER(media.name) LIKE 'screenshot%' " +
                "OR LOWER(media.name) LIKE 'screen shot%' OR LOWER(media.path) LIKE '%/screenshots/%'))"

        else -> "0"
    }

    /** In the folder or below it, not in a folder whose name only starts the same way. */
    private fun folder(path: String, args: MutableList<Any>): String {
        var prefix = path.trim().let { if (it.startsWith("/")) it else "/$it" }.trimEnd('/')
        if (prefix.isEmpty()) return "1"
        prefix = escape(prefix.lowercase())
        args += "$prefix/%"
        return "LOWER(media.path) LIKE ? ESCAPE '\\'"
    }

    private fun contains(columns: List<String>, text: String, args: MutableList<Any>): String {
        val needle = text.trim()
        if (needle.isEmpty()) return "0"
        val pattern = "%${escape(needle)}%"
        return columns.joinToString(" OR ", "(", ")") {
            args += pattern
            "$it LIKE ? ESCAPE '\\'"
        }
    }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
