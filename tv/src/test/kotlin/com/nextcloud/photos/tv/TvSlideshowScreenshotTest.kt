/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkTvAccessibility
import com.nextcloud.photos.core.testing.testAccount
import com.nextcloud.photos.tv.home.TvHomeActions
import com.nextcloud.photos.tv.home.TvHomeScreen
import com.nextcloud.photos.tv.home.TvHomeUiState
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.TvImages
import com.nextcloud.photos.tv.slideshow.TvSlideshow
import com.nextcloud.photos.tv.slideshow.TvSlideshowSettings
import com.nextcloud.photos.tv.slideshow.family
import com.nextcloud.photos.tv.slideshow.playlist
import com.nextcloud.photos.tv.ui.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset

/** Slideshows, the family slideshow's banner and Settings › Slideshows (SPEC §9, iOS TV-5, TV-6). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
class TvSlideshowScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val images = TvImages { fileId, _, _, _, _, modifier ->
        val colors = listOf(Color(0xFF1E88E5), Color(0xFFFFC107), Color(0xFF43A047), Color(0xFF8E24AA))
        Box(modifier.background(Brush.linearGradient(listOf(colors[(fileId % 4).toInt()], Color.Black))))
    }

    private fun entry(id: Long, video: Boolean = false) = TimelineEntry(
        fileId = id,
        captureTime = LocalDate.of(2024, 5, id.toInt()).atTime(12, 0).toEpochSecond(ZoneOffset.UTC),
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        captureOffset = 0,
    )

    private val photos = (1L..6L).map { entry(it, video = it == 2L) }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { TvTheme { CompositionLocalProvider(LocalTvImages provides images) { content() } } }
    }

    @Test
    fun theTitleIsOverTheFirstPhoto() {
        show { TvSlideshow(playlist("Lisbon 2024", "May 1 – 6, 2024", photos), 5, autoPlay = false) }
        compose.onNodeWithText("Lisbon 2024").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun slideshowsLeaveOutVideosAndStartAtThePhoto() {
        val source = playlist(null, null, photos, startFileId = 4)
        assertEquals(4L, source.photoAt(source.start)?.fileId)
        assertEquals(listOf(1L, 3L, 4L, 5L, 6L), (0L until 5L).map { source.photoAt(it)?.fileId })
    }

    @Test
    fun theFamilySlideshowShowsEveryPhotoOncePerRound() {
        val source = family("Family", photos, seed = 7u, start = 0)
        val round = (0L until 5L).mapNotNull { source.photoAt(it)?.fileId }.sorted()
        assertEquals(listOf(1L, 3L, 4L, 5L, 6L), round)
    }

    @Test
    fun homeHasTheFamilySlideshowBanner() {
        val album = Album(3, "Family", itemCount = 230, cover = AlbumCover(6))
        val state = TvHomeUiState(
            account = testAccount(1),
            albums = listOf(album),
            slideshow = TvSlideshowSettings(familyAlbumId = 3),
            loaded = true,
        )
        show { TvHomeScreen(state, TvHomeActions()) }
        compose.onNodeWithText("Family slideshow").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun settingsSlideshows() {
        val album = Album(3, "Family", itemCount = 230)
        val state = TvHomeUiState(
            account = testAccount(1),
            albums = listOf(album),
            slideshow = TvSlideshowSettings(intervalSeconds = 10, familyAlbumId = 3, showsClock = false),
            loaded = true,
        )
        show { TvHomeScreen(state, TvHomeActions(), initialTab = 2) }
        compose.onNodeWithText("Time per photo: 10 seconds").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }
}
