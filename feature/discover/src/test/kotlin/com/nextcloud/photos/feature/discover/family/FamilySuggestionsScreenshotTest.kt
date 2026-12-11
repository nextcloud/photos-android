/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.family.FamilyAction
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.family.FamilySuggestion
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** The family library's card in Memories and Review (SPEC §8, as iOS §16.7.2). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FamilySuggestionsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))
    private val thumbnails = PlaceCovers { fileId, _, _, modifier ->
        Box(modifier.background(colors[(fileId % colors.size).toInt()]))
    }

    private fun item(id: Long, day: LocalDate) = MediaItem(
        fileId = id,
        path = "/Photos/$id.jpg",
        name = "$id.jpg",
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE,
        size = 1,
        etag = "e$id",
        modifiedTime = 0,
        uploadTime = null,
        captureTime = day.atTime(12, 0).toEpochSecond(ZoneOffset.UTC),
        width = 4000,
        height = 3000,
        latitude = null,
        longitude = null,
        place = null,
        placeCountry = null,
        favorite = false,
        permissions = "RGDNVW",
        mountType = "",
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )

    private val day = LocalDate.of(2026, 7, 4)
    private val party = (1L..6L).map { item(it, day) }
    private val family = (11L..14L).map { item(it, LocalDate.of(2026, 10, 3)) }
    private val state = FamilySuggestionsUiState(
        settings = FamilyLibrarySettings(SharedFolder("/Family", SharedFolder.Kind.RECEIVED, "Ben")),
        suggestions = listOf(
            FamilySuggestionUi(
                FamilySuggestion(FamilySuggestion.Reason.SharedDay(day, "Lisbon"), party.map { it.fileId }),
                party,
            ),
            FamilySuggestionUi(
                FamilySuggestion(
                    FamilySuggestion.Reason.People(listOf("Anna", "Ben"), YearMonth.of(2026, 10)),
                    family.map { it.fileId },
                ),
                family,
            ),
        ),
        deselected = setOf(2L),
    )

    private fun card(darkTheme: Boolean, actions: FamilySuggestionActions = FamilySuggestionActions()) =
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { FamilySuggestionCard(state, thumbnails, actions, Modifier.padding(16.dp)) }
            }
        }

    @Test
    fun card() {
        var applied: Pair<FamilyAction, Int>? = null
        card(darkTheme = false, FamilySuggestionActions(onApply = { action, items -> applied = action to items.size }))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Move 6").performClick()
        assertEquals(FamilyAction.MOVE to 6, applied)
    }

    @Test
    @Config(qualifiers = "+night")
    fun cardDark() {
        var dismissed: List<Long>? = null
        card(darkTheme = true, FamilySuggestionActions(onDismiss = { dismissed = it }))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("Don't suggest these photos again").performClick()
        assertEquals(party.map { it.fileId }, dismissed)
    }

    private fun review(state: FamilySuggestionsUiState) = compose.setContent {
        PhotosTheme { FamilyReviewScreen(state, thumbnails, onBack = {}, actions = FamilySuggestionActions()) }
    }

    /** Two suggestions, one photo left out of the first. */
    @Test
    fun review() {
        review(state)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun reviewEmpty() {
        review(state.copy(suggestions = emptyList()))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Font scale 200 % (SPEC §6.5). */
    @Test
    @Config(fontScale = 2.0f)
    fun reviewLargeFont() {
        review(state)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
