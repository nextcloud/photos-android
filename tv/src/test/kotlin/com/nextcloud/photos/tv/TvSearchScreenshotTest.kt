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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkTvAccessibility
import com.nextcloud.photos.core.testing.testAccount
import com.nextcloud.photos.tv.home.TvHomeActions
import com.nextcloud.photos.tv.home.TvHomeScreen
import com.nextcloud.photos.tv.home.TvHomeUiState
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.TvImages
import com.nextcloud.photos.tv.search.TvSearchActions
import com.nextcloud.photos.tv.search.TvSearchScreen
import com.nextcloud.photos.tv.search.TvSearchUiState
import com.nextcloud.photos.tv.ui.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate

/** The TV's search tab (SPEC §9) on a 1080p TV: start, typing, results. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class TvSearchScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF1E88E5) to Color(0xFFFFC107), Color(0xFF43A047) to Color(0xFF00ACC1))

    private val images = TvImages { fileId, _, _, _, _, modifier ->
        val (start, end) = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(start, end))))
    }

    private fun entry(id: Long, video: Boolean = false) = TimelineEntry(
        fileId = id,
        captureTime = Instant.parse("2023-06-0${id % 9 + 1}T12:00:00Z").epochSecond,
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
        durationMs = if (video) 12_000 else null,
    )

    private val anna = SearchFilter.Person(1, "Anna")
    private val lisbon = SearchFilter.Place("Lisbon")
    private val year = SearchFilter.DateRange(LocalDate.of(2023, 1, 1), LocalDate.of(2024, 1, 1))

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { TvTheme { CompositionLocalProvider(LocalTvImages provides images) { content() } } }
    }

    private fun SemanticsNodeInteraction.pressOk() {
        requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    @Test
    fun searchTabBeforeTyping() {
        var searched: List<SearchFilter>? = null
        val state = TvSearchUiState(recents = listOf(listOf(anna, lisbon), listOf(SearchFilter.Videos)))
        show {
            TvHomeScreen(TvHomeUiState(account = testAccount(1), loaded = true), TvHomeActions(), initialTab = 2) {
                TvSearchScreen(state, TvSearchActions(onSearch = { searched = it }))
            }
        }
        compose.onNodeWithText("Anna · Lisbon").pressOk()
        assertEquals(listOf(anna, lisbon), searched)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun typingSuggestsTheSentenceFirst() {
        var added: List<SearchFilter>? = null
        val state = TvSearchUiState(
            query = "anna in lisbon",
            understood = listOf(anna, lisbon),
            suggestions = listOf(anna, SearchFilter.Text("anna in lisbon")),
        )
        show { TvSearchScreen(state, TvSearchActions(onAdd = { added = it })) }
        compose.onNodeWithText("Anna · Lisbon").pressOk()
        assertEquals(listOf(anna, lisbon), added)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun resultsWithTheirChips() {
        var removed: SearchFilter? = null
        var opened: Long? = null
        val state = TvSearchUiState(
            filters = listOf(anna, year),
            results = listOf(entry(1), entry(2, video = true), entry(3), entry(4), entry(5)),
            searched = true,
        )
        show {
            TvSearchScreen(state, TvSearchActions(onRemove = { removed = it }, onOpen = { _, id -> opened = id }))
        }
        compose.onNodeWithText("5 photos and videos").assertExists()
        compose.onNodeWithContentDescription("Anna, remove from the search").pressOk()
        assertEquals(anna, removed)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
        compose.onNodeWithText("Play slideshow").assertExists()
        assertEquals(null, opened)
    }

    @Test
    fun noResults() {
        show { TvSearchScreen(TvSearchUiState(filters = listOf(lisbon), searched = true), TvSearchActions()) }
        compose.onNodeWithText("No photos found").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }
}
