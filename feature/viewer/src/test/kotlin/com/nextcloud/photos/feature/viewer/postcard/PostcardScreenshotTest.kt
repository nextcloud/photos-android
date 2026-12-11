/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.postcard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.extras.SentPostcard
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.extras.PostcardContent
import com.nextcloud.photos.core.domain.extras.PostcardStyle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Postcards (SPEC §8): the front in each style, the back, and a card that was sent. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PostcardScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val photo: Bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRect(
            0f,
            0f,
            600f,
            400f,
            Paint().apply {
                shader =
                    LinearGradient(0f, 0f, 600f, 400f, 0xFF3B80C9.toInt(), 0xFFF2C14E.toInt(), Shader.TileMode.CLAMP)
            },
        )
    }

    private val texts = PostcardTexts("POSTCARD", "To:") { it.toString() }

    private val content = PostcardContent(
        style = PostcardStyle.CLASSIC,
        message = "Dear Grandma,\nthe sea is warm and the pastéis de nata are even better than you said. See you soon!",
        recipient = "Grandma",
        greeting = "Greetings from Lisbon",
        place = "Lisbon",
        date = LocalDate.of(2026, 7, 4),
    )

    private fun capture(state: PostcardUiState) {
        val withPhoto = state.copy(photo = photo)
        val side = if (withPhoto.turned) {
            PostcardRenderer.back(photo, withPhoto.layout, withPhoto.content, texts)
        } else {
            PostcardRenderer.front(photo, withPhoto.layout, withPhoto.content)
        }
        compose.setContent { PhotosTheme { PostcardScreen(withPhoto.copy(preview = side), PostcardActions()) } }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun classicFront() = capture(PostcardUiState(content = content))

    @Test
    fun airmailFront() = capture(PostcardUiState(content = content.copy(style = PostcardStyle.AIRMAIL)))

    @Test
    fun vintageFront() = capture(PostcardUiState(content = content.copy(style = PostcardStyle.VINTAGE)))

    @Test
    fun back() = capture(PostcardUiState(content = content, turned = true))

    @Test
    fun sent() = capture(
        PostcardUiState(
            content = content.copy(style = PostcardStyle.AIRMAIL),
            turned = true,
            sent = SentPostcard("/Postcards/2026-07-04 Lisbon", "https://cloud.example.com/s/Xy7pQ2"),
        ),
    )
}
