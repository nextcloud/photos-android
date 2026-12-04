/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.domain.zoom.LibrarySummary
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A library over three years for the zoom level screenshots (SPEC §6.4). */
object ZoomTestData {
    /** Days with 1 to 9 photos over several months of three years. */
    val entries = buildList {
        var id = 10_000L
        for (year in 2025 downTo 2023) {
            for (month in 12 downTo 1 step 2) {
                for (day in 28 downTo 4 step 8) {
                    repeat((year + month + day) % 9 + 1) { shot ->
                        add(entry(id--, ZonedDateTime.of(year, month, day, 20 - shot, 0, 0, 0, ZoneOffset.UTC)))
                    }
                }
            }
        }
    }

    private fun entry(id: Long, time: ZonedDateTime) = TimelineEntry(
        fileId = id,
        captureTime = time.toEpochSecond(),
        kind = if (id % 7 == 0L) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = id % 11 == 0L,
        isLivePhoto = false,
        blurHash = null,
    )

    /** A colour per photo, so that the cards show which photo they picked. */
    val colors = object : TileImageLoader {
        override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) {
            val hue = (entry.fileId * HUE_STEP % FULL_CIRCLE).toFloat()
            view.setImageDrawable(ColorDrawable(Color.HSVToColor(floatArrayOf(hue, SATURATION, VALUE))))
        }

        override fun clear(view: ImageView) = view.setImageDrawable(null)
    }

    fun state(
        zoom: LibraryZoomLevel,
        collection: TimelineFilter? = null,
        online: Boolean = true,
        columns: Int = LibraryUiState.DEFAULT_COLUMNS,
    ): LibraryUiState {
        val shown = if (collection == TimelineFilter.FAVORITES) entries.filter { it.favorite } else entries
        return LibraryUiState(
            filter = collection ?: TimelineFilter.ALL,
            items = TimelineSections.flatten(TimelineSections.group(shown, Grouping.DAY, ZoneOffset.UTC)),
            loaded = true,
            sync = SyncStatus(lastSuccess = System.currentTimeMillis() / MILLIS),
            zoom = zoom,
            columns = columns,
            summary = LibrarySummary(shown, ZoneOffset.UTC),
            online = online,
        )
    }

    private const val MILLIS = 1000L
    private const val HUE_STEP = 37L
    private const val FULL_CIRCLE = 360L
    private const val SATURATION = 0.45f
    private const val VALUE = 0.8f
}
