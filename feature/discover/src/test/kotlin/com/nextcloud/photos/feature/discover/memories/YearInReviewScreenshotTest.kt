/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.GeoPoint
import com.nextcloud.photos.core.domain.films.YearInReview
import com.nextcloud.photos.core.domain.films.YearReviewItem
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The year in review (SPEC §8): its cards on a phone, light and dark, and "Play film". */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class YearInReviewScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val photos = PlaceCovers { fileId, _, _, modifier ->
        val color = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.5f)))))
    }

    private val lisbon = GeoPoint(38.72, -9.14)
    private val porto = GeoPoint(41.15, -8.61)

    private fun item(
        id: Long,
        at: LocalDateTime,
        favorite: Boolean = false,
        place: String? = null,
        people: List<String> = emptyList(),
        labels: Set<String> = emptySet(),
    ) = YearReviewItem(
        fileId = id,
        time = at.toInstant(ZoneOffset.UTC).toEpochMilli(),
        day = at.toLocalDate(),
        isFavorite = favorite,
        location = when (place) {
            "Lisbon" -> lisbon
            "Porto" -> porto
            else -> null
        },
        place = place,
        people = people,
        labels = labels,
    )

    private val review = YearInReview.of(
        2025,
        (0 until 14).map {
            item(
                it.toLong(),
                LocalDateTime.of(2025, 7, 14, 8, it),
                favorite = it % 5 == 0,
                place = "Lisbon",
                people = listOf("Ada"),
            )
        } +
            (1..6).map {
                item(
                    100L + it,
                    LocalDateTime.of(2025, 3, it, 12, 0),
                    place = "Porto",
                    people = listOf("Grace"),
                    labels = setOf("dog"),
                )
            } +
            (1..12).map {
                item(
                    200L + it,
                    LocalDateTime.of(2025, it, 20, 12, 0),
                    labels = if (it ==
                        1
                    ) {
                        setOf("snow")
                    } else {
                        emptySet()
                    },
                )
            },
    )

    private val etags = (0L..300L).associateWith { "e$it" }

    // Ada's face in the upper left of her cover, Grace without a known box (the cover's middle).
    private val faces = mapOf(
        "Ada" to PersonCover(13, "e13", FaceBox(0.1, 0.1, 0.2, 0.3), 4000, 3000),
        "Grace" to PersonCover(106, "e106", null, 3000, 4000),
    )

    private val faceCovers = PersonCovers { cover, _, modifier ->
        val color = colors[(cover.fileId % colors.size).toInt()]
        Box(modifier.background(Brush.radialGradient(listOf(Color.White, color))))
    }

    private fun show(page: Int, darkTheme: Boolean = false, onPlay: () -> Unit = {}) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                YearInReviewScreen(
                    year = 2025,
                    state = YearInReviewUiState(review, etags, loaded = true, faces = faces),
                    photos = photos,
                    onBack = {},
                    onPlayFilm = onPlay,
                    initialPage = page,
                    faces = faceCovers,
                )
            }
        }
    }

    private fun page(card: YearInReview.Card) = review.cards.indexOf(card)

    @Test
    fun intro() {
        show(0)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun introDark() {
        show(0, darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun busiestDay() {
        show(page(YearInReview.Card.BUSIEST_DAY))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun topMonth() {
        show(page(YearInReview.Card.TOP_MONTH))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun travel() {
        show(page(YearInReview.Card.TRAVEL))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun people() {
        show(page(YearInReview.Card.PEOPLE))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The numbers count up from 0 when a card shows (as iOS `CountUp`): here part of the way. */
    @Test
    fun busiestDayCountingUp() {
        compose.mainClock.autoAdvance = false
        show(page(YearInReview.Card.BUSIEST_DAY))
        compose.mainClock.advanceTimeBy(COUNTING_MS)
        compose.onRoot().captureRoboImage()
        compose.mainClock.advanceTimeBy(DONE_MS)
        compose.onNodeWithText("14").assertExists()
    }

    @Test
    fun bestOf() {
        show(page(YearInReview.Card.BEST_OF))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun playsTheYearsFilm() {
        var played = 0
        show(0) { played++ }
        compose.onNodeWithContentDescription("Play film").performClick()
        assertEquals(1, played)
    }

    /** "Share cards as images…" (as iOS): every card as drawn, also those not on screen. */
    @Test
    fun sharesEveryCardAsAnImage() {
        val shared = mutableListOf<List<Bitmap>>()
        compose.setContent {
            PhotosTheme {
                YearInReviewScreen(
                    year = 2025,
                    state = YearInReviewUiState(review, etags, loaded = true, faces = faces),
                    photos = photos,
                    onBack = {},
                    onPlayFilm = {},
                    faces = faceCovers,
                    onShareImages = { shared += it },
                    onExportVideo = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Share").performClick()
        compose.onNode(isPopup()).captureRoboImage()
        compose.onNodeWithText("Share cards as images…").performClick()
        compose.waitUntil(TIMEOUT_MS) { shared.isNotEmpty() }
        val cards = shared.single()
        assertEquals(review.cards.size, cards.size)
        assertTrue(cards.all { it.width > 0 && it.height > it.width })
    }

    /** The cards' video: cards cross-fade, each pushed in a little; the first fades in from black. */
    @Test
    fun cardsVideoFrame() {
        val cards = colors.map { color ->
            Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888).also { it.eraseColor(color.toArgb()) }
        }
        val plan = FilmPlan.ofCards(cards.size)
        val frame = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        val crossfade = plan.segments[1].start + 0.4
        YearCardsExport.drawFrame(Canvas(frame), plan, cards, crossfade, Paint(), Paint())
        val middle = frame.getPixel(90, 160)
        assertTrue(middle != colors[0].toArgb() && middle != colors[1].toArgb())
        assertEquals(1080 to 1920, YearCardsExport.WIDTH to YearCardsExport.HEIGHT)
    }

    private companion object {
        const val COUNTING_MS = 700L
        const val DONE_MS = 2_000L
        const val TIMEOUT_MS = 5_000L
    }
}
