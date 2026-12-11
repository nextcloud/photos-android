/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetInterval
import com.nextcloud.photos.core.model.WidgetSource
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.testing.testAccount
import com.nextcloud.photos.widgets.config.WidgetConfigActions
import com.nextcloud.photos.widgets.config.WidgetConfigScreen
import com.nextcloud.photos.widgets.config.WidgetConfigUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widget configuration (SPEC §7.22): account, photos, how often they change. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetConfigScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val alice = testAccount(1)
    private val state = WidgetConfigUiState(
        kind = WidgetKind.PHOTO_FRAME,
        config = WidgetConfig(source = WidgetSource.Favorites, interval = WidgetInterval.HOUR, shuffle = true),
        accounts = listOf(alice, testAccount(2, server = "https://other.example.com")),
        account = alice,
        albums = listOf(
            Album(1, "Lisbon 2025"),
            Album(2, "Family", owner = AlbumOwner("bob", "Bob")),
        ),
        loaded = true,
    )

    private fun show(
        state: WidgetConfigUiState,
        dark: Boolean = false,
        actions: WidgetConfigActions = WidgetConfigActions(),
    ) {
        compose.setContent { PhotosTheme(darkTheme = dark) { WidgetConfigScreen(state, actions) } }
    }

    @Test
    fun photoFrame() {
        show(state)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun photoFrameDark() {
        show(state, dark = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun albumWidgetOffersFavouritesAndAlbums() {
        var chosen: WidgetSource? = null
        show(
            state.copy(kind = WidgetKind.ALBUM, accounts = listOf(alice)),
            actions = WidgetConfigActions(onSource = { chosen = it }),
        )
        compose.onNodeWithText("Family").performClick()
        assertEquals(WidgetSource.Album(2, "Family", shared = true), chosen)
        compose.onNodeWithText("Every hour").assertDoesNotExist()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
