/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.GeoPoint
import com.nextcloud.photos.core.domain.films.filmShot
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import com.nextcloud.photos.core.model.FilmStyle
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.testing.checkAccessibility
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** The memory film (SPEC §8): title card, pictures in each style, a trip's flight, the controls and the style menu. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MemoryFilmScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(
        intArrayOf(0xFF3E6D8E.toInt(), 0xFFB5D3E7.toInt()),
        intArrayOf(0xFFC9803B.toInt(), 0xFF6B2E12.toInt()),
        intArrayOf(0xFF5B8C5A.toInt(), 0xFFE8E3A0.toInt()),
    )

    /** Pictures as gradients, landscape and portrait, so the frame shows the crop and the blurred fill. */
    private val pictures = FilmPictures { item, _ ->
        val width = item.width ?: 400
        val height = item.height ?: 300
        Bitmap.createBitmap(width / 10, height / 10, Bitmap.Config.ARGB_8888).also { bitmap ->
            val (start, end) = colors[(item.fileId % colors.size).toInt()].let { it[0] to it[1] }
            Canvas(bitmap).drawPaint(
                Paint().apply {
                    shader =
                        LinearGradient(
                            0f,
                            0f,
                            bitmap.width.toFloat(),
                            bitmap.height.toFloat(),
                            start,
                            end,
                            Shader.TileMode.CLAMP,
                        )
                },
            )
        }
    }

    private fun item(
        id: Long,
        portrait: Boolean = false,
        place: String? = null,
        lat: Double? = null,
        lon: Double? = null,
    ) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null,
        captureTime = 1_748_800_000L + id * 3_600, width = if (portrait) 3000 else 4000,
        height = if (portrait) 4000 else 3000, latitude = lat, longitude = lon, place = place, placeCountry = null,
        favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = true, blurHash = null,
        livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    private val items = listOf(
        item(1, place = "Lisbon", lat = 38.72, lon = -9.14),
        item(2, portrait = true, place = "Lisbon", lat = 38.72, lon = -9.14),
        item(3, place = "Porto", lat = 41.15, lon = -8.61),
    )

    private val memory = Memory(
        id = "trip-1",
        kind = MemoryKind.Trip(listOf("Lisbon", "Porto")),
        firstDay = LocalDate.of(2025, 6, 1),
        lastDay = LocalDate.of(2025, 6, 4),
        cover = 1,
        items = items.map { it.fileId },
    )

    private fun state(style: FilmStyle = FilmStyle.CINEMATIC): FilmUiState {
        val days = listOf(LocalDate.of(2025, 6, 1), LocalDate.of(2025, 6, 1), LocalDate.of(2025, 6, 3))
        val shots = items.mapIndexed { index, item -> item.filmShot(days[index], null, false) }
        val plan = FilmPlan.of(shots, cover = 1, flights = true, style = style)
        return FilmUiState(
            memory = memory,
            plan = plan,
            items = items,
            choice = FilmChoice(style, FilmSoundtrack.STYLE),
            ownMusic = SlideshowMusic("Summer", File("music")),
            music = File("score.wav"),
            loaded = true,
        )
    }

    private fun show(
        state: FilmUiState,
        time: (FilmPlan) -> Double,
        darkTheme: Boolean = false,
        controls: Boolean = false,
        chosen: (FilmChoice) -> Unit = {},
    ) {
        val plan = requireNotNull(state.plan)
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                MemoryFilm(
                    state = state,
                    pictures = pictures,
                    onClose = {},
                    onChoose = { choice, _ -> chosen(choice) },
                    initialTime = time(plan),
                    initialControls = controls,
                    initialPlaying = false,
                    preparing = Dispatchers.Unconfined,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun FilmPlan.middleOf(content: FilmContent): Double =
        segments.first { it.content == content }.let { it.start + it.duration / 2 }

    @Test
    fun titleCard() {
        show(state(), { 1.5 })
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun titleCardDark() {
        show(state(), { 1.5 }, darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun landscapePhotoWithControls() {
        show(state(), { it.middleOf(FilmContent.Shot(0)) }, controls = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun landscapePhotoWithControlsDark() {
        show(state(), { it.middleOf(FilmContent.Shot(0)) }, darkTheme = true, controls = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun portraitPhotoOverItsBlur() {
        show(state(), { it.middleOf(FilmContent.Shot(1)) })
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun blackAndWhite() {
        show(state(FilmStyle.BLACK_AND_WHITE), { it.middleOf(FilmContent.Shot(0)) })
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun superEight() {
        show(state(FilmStyle.SUPER_EIGHT), { it.middleOf(FilmContent.Shot(0)) })
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun flightBetweenStops() {
        show(state(), { plan ->
            plan.segments.first { it.content is FilmContent.Flight }.let {
                it.start +
                    it.duration * 0.6
            }
        })
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun theEndOffersToPlayAgain() {
        show(state(), { it.duration })
        compose.onNodeWithText("Play again").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun theStyleMenuChangesStyleAndMusic() {
        val chosen = mutableListOf<FilmChoice>()
        show(state(), { it.middleOf(FilmContent.Shot(0)) }, controls = true) { chosen += it }
        compose.onNodeWithContentDescription("Style").performClick()
        compose.onNodeWithText("Super 8").performClick()
        compose.onNodeWithContentDescription("Style").performClick()
        compose.onNodeWithText("Summer").performClick()
        assertEquals(
            listOf(
                FilmChoice(FilmStyle.SUPER_EIGHT, FilmSoundtrack.STYLE),
                FilmChoice(FilmStyle.CINEMATIC, FilmSoundtrack.MINE),
            ),
            chosen,
        )
    }

    @Test
    fun aMemoryOfManyPlacesNamesItsFlight() {
        val plan = requireNotNull(state().plan)
        val flight = plan.segments.first { it.content is FilmContent.Flight }.content as FilmContent.Flight
        assertEquals("Lisbon", flight.fromName)
        assertEquals("Porto", flight.toName)
        assertEquals(GeoPoint(41.15, -8.61), flight.to)
    }
}
