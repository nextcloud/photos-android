/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLinks
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset

/** The public album viewer (SH-6): the album, a photo, a link that does not open, loading; and "Open public link". */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PublicAlbumScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val link = PublicAlbumLink("https://cloud.example.com", "Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56")

    private val photos = (1L..14).map { id ->
        PublicPhoto(
            fileId = id,
            childName = "$id-IMG_$id.jpg",
            name = "IMG_$id.jpg",
            mimeType = if (id == 3L) "video/mp4" else "image/jpeg",
            captureTime = LocalDate.of(2025, 7, 4).atStartOfDay().toEpochSecond(ZoneOffset.UTC) - id * DAY,
        )
    }

    private val album = PublicAlbumUiState(
        link = link,
        loading = false,
        album = PublicAlbum(
            title = "Lisbon 2025",
            description = "Our week by the sea",
            location = "Lisbon",
            photos = photos,
        ),
    )

    /** Coloured squares instead of previews. */
    private val images = PublicAlbumImages { photo, _, _, modifier ->
        Box(modifier.background(COLORS[(photo.fileId % COLORS.size).toInt()]))
    }

    private fun screen(state: PublicAlbumUiState, darkTheme: Boolean = false, viewing: Long? = null) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                PublicAlbumScreen(
                    state = state,
                    images = images,
                    onClose = {},
                    onRetry = {},
                    onSave = {},
                    initialViewing = viewing,
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun album() = screen(album)

    @Test
    @Config(qualifiers = "+night")
    fun albumDark() = screen(album, darkTheme = true)

    @Test
    fun photo() = screen(album, viewing = 2)

    @Test
    fun photoSaving() = screen(album.copy(saving = 2), viewing = 2)

    @Test
    fun notFound() = screen(PublicAlbumUiState(link, loading = false, failure = PublicAlbumUiState.Failure.NOT_FOUND))

    @Test
    @Config(qualifiers = "+night")
    fun unreachableDark() = screen(
        PublicAlbumUiState(link, loading = false, failure = PublicAlbumUiState.Failure.UNREACHABLE),
        darkTheme = true,
    )

    @Test
    fun loading() = screen(PublicAlbumUiState(link))

    @Test
    fun openLink() = dialog("https://cloud.example.com/index.php/apps/photos/public/Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56")

    @Test
    @Config(qualifiers = "+night")
    fun openLinkInvalidDark() = dialog("https://cloud.example.com/s/Ab12Cd34", darkTheme = true)

    /** The dialog's content (a text field in a dialog never lets Robolectric's Compose idle). */
    private fun dialog(text: String, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Box(Modifier.padding(24.dp)) {
                        OpenPublicLinkContent(
                            text,
                            onText = {},
                            valid = PublicAlbumLinks.parse(text) != null,
                            onGo = {},
                        )
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private companion object {
        const val DAY = 24 * 60 * 60L
        val COLORS = listOf(Color(0xFF6A8CAF), Color(0xFFB5838D), Color(0xFF81B29A), Color(0xFFE07A5F))
    }
}
