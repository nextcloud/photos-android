/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.ui.LocalCovered
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The viewer's scene (SPEC §6.2): the screen below stays composed under it, hidden from TalkBack, and back reaches the
 * overlay's own handler first, which animates before it closes.
 */
@RunWith(AndroidJUnit4::class)
class FullScreenOverlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Serializable
    private data object Below : NavKey

    @Serializable
    private data object Over : NavKey

    @Test
    fun backClosesAnOverlayWithoutItsOwnHandlerAndNeverTheApp() {
        val backStack = mutableStateListOf<NavKey>(Below, Over)
        compose.setContent {
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                sceneStrategies = listOf(FullScreenOverlaySceneStrategy()),
                entryProvider = entryProvider {
                    entry<Below> { Text("Below") }
                    entry<Over>(metadata = FullScreenOverlaySceneStrategy.overlay()) { Text("Over") }
                },
            )
        }
        compose.waitForIdle()
        // NavDisplay leaves back to overlay scenes: without the scene's own handler there was none, and a back
        // gesture ended in the activity (the app closed).
        assertTrue(compose.runOnUiThread { compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() })

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(listOf<NavKey>(Below), backStack.toList())
        assertFalse("back reached the activity", compose.activity.isFinishing)
    }

    @Test
    fun keepsTheScreenBelowAndHandsBackToTheOverlay() {
        val backStack = mutableStateListOf<NavKey>(Below, Over)
        var compositionsBelow = 0
        var covered: Boolean? = null
        var overlayHandledBack = false
        compose.setContent {
            val overlayShown = remember { derivedStateOf { backStack.lastOrNull() == Over } }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                sceneStrategies = listOf(FullScreenOverlaySceneStrategy()),
                entryDecorators = listOf(coveredByOverlayDecorator(overlayShown)),
                entryProvider = entryProvider {
                    entry<Below> {
                        remember { compositionsBelow++ }
                        covered = LocalCovered.current
                        Text("Below")
                    }
                    entry<Over>(metadata = FullScreenOverlaySceneStrategy.overlay()) {
                        PredictiveBackHandler { events ->
                            events.collect {}
                            overlayHandledBack = true
                            backStack.removeLastOrNull()
                        }
                        Text("Over")
                    }
                },
            )
        }
        compose.onNodeWithText("Over").assertExists()
        // Composed, but hidden from TalkBack.
        compose.onNodeWithText("Below").assertDoesNotExist()
        assertEquals(true, covered)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertTrue(overlayHandledBack)
        compose.onNodeWithText("Below").assertExists()
        assertEquals(false, covered)
        assertEquals("the screen below was not composed again", 1, compositionsBelow)
    }
}
