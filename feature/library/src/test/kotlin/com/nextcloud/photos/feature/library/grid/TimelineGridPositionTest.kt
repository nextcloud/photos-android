/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** The grid keeps its scroll position when it comes back, for example after closing the viewer. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class TimelineGridPositionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val entries = (0 until ENTRY_COUNT).map { i ->
        TimelineEntry(
            fileId = 10_000L - i,
            captureTime = ZonedDateTime.of(2025, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC).minusDays(i / PER_DAY.toLong())
                .toEpochSecond(),
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = false,
            isLivePhoto = false,
            blurHash = null,
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))

    @Test
    fun keepsScrollPositionWhenRecreated() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            PhotosTheme {
                TimelineGrid(
                    items = items,
                    columns = COLUMNS,
                    images = TileImageLoader.None,
                    onColumnsChange = {},
                    onPhotoClick = {},
                    describe = { "" },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { recycler().scrollBy(0, SCROLL_PX) }
        compose.waitForIdle()
        val before = compose.runOnUiThread { firstVisible() }
        assertNotEquals(0 to 0, before)

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        assertEquals(before, compose.runOnUiThread { firstVisible() })
    }

    /** Adapter position and top of the first visible item. */
    private fun firstVisible(): Pair<Int, Int> {
        val recycler = recycler()
        val manager = recycler.layoutManager as GridLayoutManager
        val position = manager.findFirstVisibleItemPosition()
        return position to (manager.findViewByPosition(position)?.let(manager::getDecoratedTop) ?: 0)
    }

    private fun recycler(): RecyclerView = requireNotNull(find(compose.activity.window.decorView))

    private fun find(view: View): RecyclerView? = when (view) {
        is RecyclerView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private companion object {
        const val ENTRY_COUNT = 400
        const val PER_DAY = 7
        const val COLUMNS = 4
        const val SCROLL_PX = 5_000
    }
}
