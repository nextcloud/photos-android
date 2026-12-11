/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Then and now" (SPEC §7.8, as iOS §15.6 TN-3, TN-4): the row in Places, all spots, a spot, the time-lapse. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ThenAndNowScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val covers = PlaceCovers { fileId, _, _, modifier ->
        val color = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
    }

    private fun spot(id: String, name: String?, vararg years: Int) = ThenAndNowSpot(
        id,
        GeoCoordinate(38.7139, -9.1334),
        name,
        "PT",
        years.mapIndexed { index, year -> ThenAndNowSpot.Year(year, (1..(index + 2)).map { year * 10L + it }) },
    )

    private val state = ThenAndNowUiState(
        loaded = true,
        spots = listOf(
            spot("lisbon", "Lisbon", 2014, 2019, 2025),
            spot("rome", "Rome", 2011, 2022),
            spot("here", null, 2018, 2024),
        ),
    )

    private fun content(darkTheme: Boolean = false, body: @Composable () -> Unit) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { body() } } }
    }

    private val noActions = ThenAndNowActions({}, { _, _ -> }, {})

    @Test
    fun placesWithTheRow() {
        content {
            PlacesScreen(
                state = PlacesUiState(
                    loaded = true,
                    groups = Places.grouped(listOf(Place("Lisbon", 212, cover = 1), Place("Rome", 31, cover = 2))),
                ),
                covers = covers,
                onOpen = {},
                onRefresh = {},
                header = { ThenAndNowRow(state, covers, onOpenSpot = {}, onSeeAll = {}) },
            )
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun allSpots() {
        content { ThenAndNowListScreen(state, covers, onOpenSpot = {}, onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun noSpots() {
        content { ThenAndNowListScreen(ThenAndNowUiState(loaded = true), covers, onOpenSpot = {}, onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun spot() {
        var exports = 0
        content {
            ThenAndNowSpotScreen(
                state.spots[0],
                emptyMap(),
                covers,
                noActions,
                onBack = {},
                onExportVideo = { exports++ },
            )
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Export video…").performClick()
        assertEquals(1, exports)
    }

    /** The time-lapse as a video (as iOS): landscape here, the year in the lower left, mid-fade into the next. */
    @Test
    fun timeLapseVideoFrame() {
        val pictures = listOf(0xFF3E6D8E.toInt(), 0xFFC9803B.toInt(), 0xFF5B8C5A.toInt()).map { color ->
            Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
                .also { it.eraseColor(color) }
        }
        val video = TimeLapseVideo(listOf(2014, 2019, 2025), pictures)
        assertEquals(1920 to 1080, video.width to video.height)
        val tall = List(2) { Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888) }
        val portrait = TimeLapseVideo(listOf(2020, 2021), tall)
        assertEquals(1080 to 1920, portrait.width to portrait.height)
        assertEquals("Lisbon 2014–2025", TimeLapseVideo.title(state.spots[0], "This place"))
        val frame = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        video.draw(Canvas(frame), video.plan.hold + video.plan.fade / 2)
        content {
            Image(frame.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "+night")
    fun spotDark() {
        content(darkTheme = true) { ThenAndNowSpotScreen(state.spots[0], emptyMap(), covers, noActions, onBack = {}) }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** A year opens its photo with the year's area; "All photos from here" the whole spot's. */
    @Test
    fun yearsOpenTheirPhotos() {
        val opened = mutableListOf<Pair<Long, MapArea>>()
        val areas = mutableListOf<MapArea>()
        content {
            ThenAndNowSpotScreen(
                state.spots[1],
                emptyMap(),
                covers,
                ThenAndNowActions({}, { id, area -> opened += id to area }, { areas += it }),
                onBack = {},
            )
        }
        compose.onNodeWithText("2022").performClick()
        compose.onNodeWithText("All photos from here").performClick()
        assertEquals(20221L, opened.single().first)
        assertTrue(opened.single().second.from != null)
        assertEquals(null, areas.single().from)
    }

    @Test
    fun timeLapseFading() {
        content {
            TimeLapsePlayer(state.spots[0], emptyMap(), covers, onClose = {}, startAt = 2.3, animate = false)
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
