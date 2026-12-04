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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.domain.zoom.LibrarySummary
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Years, Months and Days (SPEC §6.4). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryZoomScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** Days with 1 to 9 photos over several months of three years. */
    private val entries = buildList {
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
    private val colors = object : TileImageLoader {
        override fun load(view: ImageView, entry: TimelineEntry, sizePx: Int) {
            val hue = (entry.fileId * HUE_STEP % FULL_CIRCLE).toFloat()
            view.setImageDrawable(ColorDrawable(Color.HSVToColor(floatArrayOf(hue, SATURATION, VALUE))))
        }

        override fun clear(view: ImageView) = view.setImageDrawable(null)
    }

    private fun state(zoom: LibraryZoomLevel, collection: TimelineFilter?, online: Boolean): LibraryUiState {
        val shown = if (collection == TimelineFilter.FAVORITES) entries.filter { it.favorite } else entries
        return LibraryUiState(
            filter = collection ?: TimelineFilter.ALL,
            items = TimelineSections.flatten(TimelineSections.group(shown, Grouping.DAY, ZoneOffset.UTC)),
            loaded = true,
            sync = SyncStatus(lastSuccess = System.currentTimeMillis() / MILLIS),
            zoom = zoom,
            summary = LibrarySummary(shown, ZoneOffset.UTC),
            online = online,
        )
    }

    @Test
    fun years() = capture(LibraryZoomLevel.YEARS)

    @Test
    fun months() = capture(LibraryZoomLevel.MONTHS)

    @Test
    fun days() = capture(LibraryZoomLevel.DAYS)

    @Test
    @Config(qualifiers = "+night")
    fun daysDark() = capture(LibraryZoomLevel.DAYS, darkTheme = true)

    /** A collection (Favourites) has the same levels as the Library. */
    @Test
    fun favouritesMonths() = capture(LibraryZoomLevel.MONTHS, collection = TimelineFilter.FAVORITES)

    /** The cards keep showing what is saved on the device, under the offline banner (SPEC §6.3). */
    @Test
    fun yearsOffline() = capture(LibraryZoomLevel.YEARS, online = false)

    private fun capture(
        zoom: LibraryZoomLevel,
        darkTheme: Boolean = false,
        collection: TimelineFilter? = null,
        online: Boolean = true,
    ) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                LibraryScreen(
                    state = state(zoom, collection, online),
                    images = colors,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    fixedFilter = collection,
                    onBack = collection?.let { {} },
                )
            }
        }
        compose.onRoot().captureRoboImage()
    }

    private companion object {
        const val MILLIS = 1000L
        const val HUE_STEP = 37L
        const val FULL_CIRCLE = 360L
        const val SATURATION = 0.45f
        const val VALUE = 0.8f
    }
}
