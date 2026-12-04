/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.ui.TileLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Back closes the viewer, never the app (SPEC §6.2). */
@RunWith(AndroidJUnit4::class)
class ViewerBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var closed = 0

    /** A grid with the photo's tile on screen, so closing waits for the grid's frames as in the app. */
    private val grid = object : TileLocator {
        override fun tileBounds(fileId: Long) = Rect(0f, 0f, TILE_PX, TILE_PX)

        override fun reveal(fileId: Long) = Unit

        override fun hide(fileId: Long?) = Unit
    }

    private fun showViewer() {
        val transition = ViewerTransition(locator = { grid }, reducedMotion = false, initialProgress = 1f)
        compose.setContent {
            ViewerBackHandler(transition, currentId = 1L, morph = true, scope = rememberCoroutineScope()) { closed++ }
        }
        compose.waitForIdle()
    }

    @Test
    fun aBackGestureClosesTheViewerAndNotTheApp() {
        showViewer()
        val dispatcher = compose.activity.onBackPressedDispatcher

        compose.runOnUiThread { dispatcher.dispatchOnBackStarted(backEvent(0f)) }
        compose.waitForIdle()
        compose.runOnUiThread { dispatcher.dispatchOnBackProgressed(backEvent(HALFWAY)) }
        compose.waitForIdle()
        // A device delivers the gesture's end only while a handler is enabled; the viewer's own stays on.
        assertTrue("no back handler during the gesture", compose.runOnUiThread { dispatcher.hasEnabledCallbacks() })
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(1, closed)
        assertFalse("back reached the activity", compose.activity.isFinishing)
    }

    @Test
    fun theBackButtonClosesTheViewerAndNotTheApp() {
        showViewer()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(1, closed)
        assertFalse("back reached the activity", compose.activity.isFinishing)
    }

    private fun backEvent(progress: Float) = BackEventCompat(EDGE_X, EDGE_Y, progress, BackEventCompat.EDGE_LEFT)

    private companion object {
        const val HALFWAY = 0.5f
        const val EDGE_X = 0f
        const val EDGE_Y = 500f
        const val TILE_PX = 100f
    }
}
