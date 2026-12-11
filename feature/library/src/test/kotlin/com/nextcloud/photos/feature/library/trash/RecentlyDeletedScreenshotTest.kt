/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.LockedMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Recently deleted (SPEC §7.14): by deletion day, selection, the item sheet, confirmations, empty and locked. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class RecentlyDeletedScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 7)
    private val items = (0 until 11).map { i ->
        val deleted = ZonedDateTime.of(2026, 12, 7 - i / 4 - (if (i >= 8) 3 else 0), 18 - i, 0, 0, 0, ZoneOffset.UTC)
        val video = i % 5 == 2
        val name = if (video) "VID_$i.mp4" else "IMG_$i.jpg"
        TrashedItem(
            trashName = "$name.d${deleted.toEpochSecond()}",
            fileId = 100L + i,
            originalName = name,
            originalLocation = "Photos/2026/$name",
            deletedAt = deleted.toEpochSecond(),
            mimeType = if (video) "video/mp4" else "image/jpeg",
            size = 1000,
        )
    }
    private val previews = TrashPreviews { item, modifier ->
        Box(modifier.background(COLORS[(item.fileId % COLORS.size).toInt()]))
    }

    @Test
    fun grid() = capture(RecentlyDeletedUiState(items = items, loaded = true))

    @Test
    @Config(qualifiers = "+night")
    fun gridDark() = capture(RecentlyDeletedUiState(items = items, loaded = true), darkTheme = true)

    @Test
    fun selection() = capture(
        RecentlyDeletedUiState(items = items, loaded = true, selection = items.take(3).map { it.trashName }.toSet()),
    )

    @Test
    @Config(qualifiers = "+night")
    fun selectionDark() = capture(
        RecentlyDeletedUiState(items = items, loaded = true, selection = items.take(3).map { it.trashName }.toSet()),
        darkTheme = true,
    )

    @Test
    fun itemDetails() = details(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun itemDetailsDark() = details(darkTheme = true)

    @Test
    fun confirmEmpty() {
        setContent(RecentlyDeletedUiState(items = items, loaded = true, confirmation = TrashConfirmation.Empty))
        compose.onNode(isDialog()).captureRoboImage()
    }

    @Test
    fun confirmDeleteOne() {
        val state = RecentlyDeletedUiState(
            items = items,
            loaded = true,
            confirmation = TrashConfirmation.Delete(items.take(1)),
        )
        setContent(state)
        compose.onNode(isDialog()).captureRoboImage()
    }

    @Test
    @Config(qualifiers = "+night")
    fun confirmDeleteSeveralDark() {
        val state = RecentlyDeletedUiState(
            items = items,
            loaded = true,
            confirmation = TrashConfirmation.Delete(items.take(3)),
        )
        setContent(state, darkTheme = true)
        compose.onNode(isDialog()).captureRoboImage()
    }

    /** A tap on a tile opens its details; a long press selects it. */
    @Test
    fun aTapOpensTheDetailsALongPressSelects() {
        var toggled: TrashedItem? = null
        compose.setContent {
            PhotosTheme {
                RecentlyDeletedScreen(
                    state = RecentlyDeletedUiState(items = items, loaded = true),
                    previews = previews,
                    actions = TrashActions(onToggle = { toggled = it }),
                    zone = ZoneOffset.UTC,
                    today = today,
                )
            }
        }
        compose.onNodeWithContentDescription("Photo, IMG_0.jpg", substring = true).performClick()
        compose.onNodeWithText("Was in Photos › 2026").assertExists()
        compose.onNodeWithText("Deleted today").assertExists()
        compose.onNodeWithContentDescription("Photo, IMG_1.jpg", substring = true)
            .performTouchInput { longClick() }
        assertEquals("IMG_1.jpg", toggled?.originalName)
    }

    private fun details(darkTheme: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { TrashItemDetails(items[2], previews, ZoneOffset.UTC, onRestore = {}, onDelete = {}) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun empty() = capture(RecentlyDeletedUiState(loaded = true))

    @Test
    @Config(qualifiers = "+night")
    fun emptyDark() = capture(RecentlyDeletedUiState(loaded = true), darkTheme = true)

    @Test
    fun failed() = capture(RecentlyDeletedUiState(loaded = true, failure = NetworkFailure.UNREACHABLE))

    @Test
    fun offlineWithItems() = capture(RecentlyDeletedUiState(items = items, loaded = true, online = false))

    @Test
    fun needsAScreenLock() {
        compose.setContent {
            PhotosTheme {
                Surface {
                    LockedMessage(
                        "Recently deleted is locked",
                        action = StateAction("Set screen lock") {},
                        message = "To keep it private, this needs a screen lock (PIN, pattern, password or " +
                            "fingerprint) on this device.",
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun capture(state: RecentlyDeletedUiState, darkTheme: Boolean = false) {
        setContent(state, darkTheme)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun setContent(state: RecentlyDeletedUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                RecentlyDeletedScreen(
                    state = state,
                    previews = previews,
                    actions = TrashActions(onBack = {}),
                    zone = ZoneOffset.UTC,
                    today = today,
                )
            }
        }
    }

    private companion object {
        val COLORS = listOf(Color(0xFF8DA9C4), Color(0xFFE5B97C), Color(0xFF9CC5A1), Color(0xFFCB997E))
    }
}
