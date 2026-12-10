/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.sqlite.db.SimpleSQLiteQuery
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.domain.insights.PhotoInsights
import com.nextcloud.photos.core.domain.insights.StopScale
import com.nextcloud.photos.core.model.CullingFilter

/**
 * The photos of a bar of Insights (SPEC §7.8, as iOS `InsightsStore.items`): the same rules as
 * [InsightsFilter.matches], over the camera data kept in `media_capture`, newest first. The hour is the camera's clock
 * with fallbacks to zones, which the caller checks ([InsightsFilter.Hour] here keeps every photo with camera data).
 */
internal object InsightsSql {
    private const val FOCAL = "COALESCE(c.focal_length_35, c.focal_length)"

    fun timeline(filter: InsightsFilter): SimpleSQLiteQuery {
        val args = mutableListOf<Any>()
        val condition = condition(filter, args)
        val sql = """
            ${SearchSql.TIMELINE_SELECT}
            WHERE media.is_live_photo_video = 0 AND media.kind = 'IMAGE' AND media.source_root != '$ARCHIVE_ROOT'
                AND c.facts = 1 AND $condition
            ORDER BY media.capture_time DESC, media.file_id DESC
        """.trimIndent()
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    private fun condition(filter: InsightsFilter, args: MutableList<Any>): String = when (filter) {
        is InsightsFilter.Camera -> equal("c.camera", filter.name, args)

        is InsightsFilter.Lens -> equal("c.lens", filter.name, args)

        is InsightsFilter.FocalLength -> inside(FOCAL, StopScale.FOCAL_LENGTH, filter.stop, args)

        is InsightsFilter.Aperture -> inside("c.aperture", StopScale.APERTURE, filter.stop, args)

        is InsightsFilter.Iso -> inside("c.iso", StopScale.ISO, filter.stop, args)

        is InsightsFilter.Shutter -> inside("c.exposure", StopScale.SHUTTER, filter.stop, args)

        is InsightsFilter.Hour -> "1"

        is InsightsFilter.Keepers -> {
            // Pick, or 3 stars or more without Rejected (Pick wins, as in the culling filters).
            val picked = CullingSql.condition(CullingFilter.Picks, args)
            val rated = CullingSql.condition(CullingFilter.Rating(PhotoInsights.KEEPER_STARS), args)
            val notRejected = CullingSql.condition(CullingFilter.NotRejected, args)
            val keeper = "($picked OR ($rated AND $notRejected))"
            val lens = filter.lens
            val source = if (lens != null) {
                equal("c.lens", lens, args)
            } else {
                "c.lens IS NULL AND " + equal("c.camera", filter.camera.orEmpty(), args)
            }
            "$keeper AND $source"
        }
    }

    private fun equal(column: String, value: String, args: MutableList<Any>): String {
        args += value
        return "$column = ?"
    }

    private fun inside(column: String, scale: StopScale, stop: Double, args: MutableList<Any>): String {
        val range = scale.range(stop)
        args += range.lower
        if (range.upper.isInfinite()) return "$column >= ?"
        args += range.upper
        return "$column >= ? AND $column < ?"
    }
}
