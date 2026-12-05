/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.zoom.LibraryZoomMorph
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import com.nextcloud.photos.feature.library.grid.rememberHeaderLabels
import com.nextcloud.photos.feature.library.zoom.LibraryZoomContent
import com.nextcloud.photos.feature.library.zoom.ZoomNavigator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The morph between the zoom levels (SPEC §6.4, as iOS §17.5), frozen at the start, half way and the end on the test's
 * own clock: the photos both levels show travel, the rest cross-fades.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryZoomMorphScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(ZoomTestData.state(LibraryZoomLevel.YEARS))
    private val navigator = ZoomNavigator()

    /** A tap on the second year: its key photo flies into its first month, the other years' into theirs. */
    @Test
    fun yearIntoMonthsStart() = yearIntoMonths(0)

    @Test
    fun yearIntoMonthsHalfWay() = yearIntoMonths(LibraryZoomMorph.FLIGHT_MS / 2)

    @Test
    fun yearIntoMonthsEnd() = yearIntoMonths(LibraryZoomMorph.FLIGHT_MS)

    /** A tap on a day's photo: the days' photos fly into their grid tiles, the tapped one under the finger. */
    @Test
    fun dayIntoGridStart() = dayIntoGrid(0)

    @Test
    fun dayIntoGridHalfWay() = dayIntoGrid(LibraryZoomMorph.FLIGHT_MS / 2)

    @Test
    fun dayIntoGridEnd() = dayIntoGrid(LibraryZoomMorph.FLIGHT_MS)

    private fun yearIntoMonths(afterMs: Long) {
        show()
        morph(afterMs) { navigator.openBucket(state.summary.years[1]) }
        assertEquals(LibraryZoomLevel.MONTHS, state.zoom)
    }

    private fun dayIntoGrid(afterMs: Long) {
        state = state.copy(zoom = LibraryZoomLevel.DAYS)
        show()
        morph(afterMs) { navigator.showInGrid(state.summary.days[1].highlights[1]) }
        assertEquals(LibraryZoomLevel.ALL, state.zoom)
    }

    private fun show() {
        compose.setContent {
            PhotosTheme {
                LibraryZoomContent(
                    state = state,
                    images = ZoomTestData.colors,
                    labels = rememberHeaderLabels(),
                    onColumns = { state = state.copy(columns = it) },
                    onZoom = { state = state.copy(zoom = it) },
                    modifier = Modifier.fillMaxSize(),
                    navigator = navigator,
                ) { zoom ->
                    TimelineGrid(
                        items = state.items,
                        columns = state.columns,
                        images = ZoomTestData.colors,
                        onColumnsChange = {},
                        onPhotoClick = {},
                        describe = { "" },
                        modifier = Modifier.fillMaxSize(),
                        zoom = zoom,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    /** Starts a level change, waits until its photos are on their way, then lets [afterMs] pass and captures. */
    private fun morph(afterMs: Long, start: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            start()
            Snapshot.sendApplyNotifications()
        }
        var frames = 0
        while (navigator.morph.flights.isEmpty() && frames++ < MAX_FRAMES) compose.mainClock.advanceTimeByFrame()
        assertTrue("no photos travel", navigator.morph.flights.isNotEmpty())
        if (afterMs > 0) compose.mainClock.advanceTimeBy(afterMs)
        compose.onRoot().captureRoboImage()
    }

    private companion object {
        const val MAX_FRAMES = 60
    }
}
