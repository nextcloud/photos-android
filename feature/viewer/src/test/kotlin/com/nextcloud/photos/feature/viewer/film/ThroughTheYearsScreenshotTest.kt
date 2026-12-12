/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.films.ThroughTheYearsBirthday
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.films.FilmCrop
import com.nextcloud.photos.core.domain.films.ThroughTheYears
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.testing.checkAccessibility
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** Through the years (SPEC §8, as iOS §16.6): the title, a face with date and age, the loading and the explanations. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ThroughTheYearsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tones = listOf(0xFF8E6B5A.toInt(), 0xFF5A7A8E.toInt(), 0xFF7A8E5A.toInt())

    /** A "face": a skin-coloured oval with two dark eyes where the frame's eyes are, on a coloured background. */
    private fun face(index: Int): Bitmap = Bitmap.createBitmap(PHOTO, PHOTO * 3 / 4, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(tones[index % tones.size])
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.rgb(232, 190, 160)
        canvas.drawOval(EYE_X - 60f, EYE_Y - 70f, EYE_X + 100f + 60f, EYE_Y + 130f, paint)
        paint.color = Color.rgb(40, 30, 30)
        canvas.drawCircle(EYE_X.toFloat(), EYE_Y.toFloat(), 8f, paint)
        canvas.drawCircle(EYE_X + 100f, EYE_Y.toFloat(), 8f, paint)
    }

    private val pictures = FilmPictures { item, _ -> face(item.fileId.toInt()) }

    private fun item(id: Long) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.jpg", name = "IMG_$id.jpg", mimeType = "image/jpeg",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null,
        captureTime = 0, width = PHOTO, height = PHOTO * 3 / 4, latitude = null, longitude = null, place = null,
        placeCountry = null, favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = true,
        blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    private val dates = listOf(LocalDate.of(2019, 3, 4), LocalDate.of(2021, 7, 9), LocalDate.of(2024, 11, 2))

    private val frames = dates.mapIndexed { index, date ->
        val id = index + 1L
        YearsFrame(
            pick = ThroughTheYears.Pick(ThroughTheYears.Sample(id, date, null), date.withDayOfMonth(1)),
            eyes = ThroughTheYears.Eyes(
                ThroughTheYears.Point(EYE_X.toDouble(), EYE_Y.toDouble()),
                ThroughTheYears.Point(EYE_X + 100.0, EYE_Y.toDouble()),
            ),
            eyesWidth = PHOTO,
            item = item(id),
        )
    }

    private val ready = YearsUiState(
        person = "Anna",
        phase = YearsPhase.Ready,
        frames = frames,
        period = ThroughTheYears.Period.SEASON,
        birthday = ThroughTheYearsBirthday(LocalDate.of(2018, 5, 3), fromContacts = true),
        music = File("calm.wav"),
    )

    private fun show(state: YearsUiState, time: Double = 0.0) {
        compose.setContent {
            PhotosTheme(darkTheme = true) {
                ThroughTheYearsFilm(
                    state = state,
                    pictures = pictures,
                    onClose = {},
                    onSpeed = {},
                    onBirthday = {},
                    initialTime = time,
                    initialPlaying = false,
                    preparing = Dispatchers.Unconfined,
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun middleOf(card: Int): Double {
        val plan = requireNotNull(ready.plan)
        return plan.segments[card].let { it.start + it.duration / 2 }
    }

    /** After the dissolve into [card]. */
    private fun nearEndOf(card: Int): Double = requireNotNull(ready.plan).segments[card].let {
        it.start + it.duration * NEAR_END
    }

    @Test
    fun title() = show(ready, middleOf(0))

    /** A face of 2021 with its date and age (from the birthday in Contacts). */
    @Test
    fun faceWithDateAndAge() = show(ready, nearEndOf(2))

    @Test
    fun loading() = show(ready.copy(phase = YearsPhase.Loading(5, 12), latest = face(0), frames = emptyList()))

    @Test
    fun notEnoughPhotos() = show(YearsUiState(person = "Anna", phase = YearsPhase.NotEnough))

    @Test
    fun noRecognize() = show(YearsUiState(person = "Anna", phase = YearsPhase.NoRecognize))

    @Test
    fun wording() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("March 2019", YearsTexts.date(dates[0], ThroughTheYears.Period.MONTH, Locale.US))
        assertEquals("2019", YearsTexts.date(dates[0], ThroughTheYears.Period.YEAR, Locale.US))
        assertEquals("8 months old", YearsTexts.age(resources, LocalDate.of(2019, 1, 3), LocalDate.of(2018, 5, 3)))
        assertEquals("6 years old", YearsTexts.age(resources, dates[2], LocalDate.of(2018, 5, 3)))
        assertNull(YearsTexts.age(resources, dates[0], LocalDate.of(2020, 1, 1)))
        assertEquals("2019 – 2024", YearsTexts.span(dates[0], dates[2]))
        assertEquals("2019", YearsTexts.span(dates[0], dates[0]))
    }

    /** The face's eyes land on the eye line of the square frame, level and 17 % of it apart. */
    @Test
    fun theFrameLinesUpTheEyes() {
        val frame = YearsFaces.frame(face(0), frames[0].eyes, PHOTO, SIDE)
        val y = (ThroughTheYears.EYE_LINE.y * SIDE).toInt()
        val half = (ThroughTheYears.EYE_DISTANCE * SIDE / 2).toInt()
        val middle = SIDE / 2
        // The eyes are dark, the skin between them light.
        assertTrue(Color.red(frame.getPixel(middle - half, y)) < DARK)
        assertTrue(Color.red(frame.getPixel(middle + half, y)) < DARK)
        assertTrue(Color.red(frame.getPixel(middle, y)) > DARK)
    }

    @Test
    fun theFaceRecognizeMarkedIsTheOne() {
        val left = FilmCrop(0.1, 0.1, 0.2, 0.2)
        val right = FilmCrop(0.6, 0.1, 0.3, 0.3)
        assertEquals(0, YearsFaces.bestFace(listOf(left, right), FilmCrop(0.12, 0.1, 0.2, 0.2)))
        assertEquals("the largest without a box", 1, YearsFaces.bestFace(listOf(left, right), null))
        assertNull(
            "someone else's face is never taken",
            YearsFaces.bestFace(listOf(left), FilmCrop(0.7, 0.7, 0.1, 0.1)),
        )
        assertTrue(YearsFaces.isFrontal(20.0))
        assertTrue(!YearsFaces.isFrontal(50.0))
    }

    private companion object {
        const val PHOTO = 800
        const val EYE_X = 350
        const val EYE_Y = 260
        const val SIDE = 640
        const val DARK = 120
        const val NEAR_END = 0.9
    }
}
