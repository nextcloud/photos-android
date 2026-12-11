/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ratings and flags (SPEC §7.8): the menus, the viewer's pill and the confirmation after a key. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CullingScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { content() } }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Composable
    private fun Menu(content: @Composable () -> Unit) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.width(MENU_WIDTH.dp)) {
            Column { content() }
        }
    }

    @Test
    fun menuEntries() = capture { Menu { CullingMenuEntries(onOpen = {}) } }

    @Test
    fun ratingSubmenu() = capture {
        Menu {
            CullingSubmenuItems(
                CullingSubmenu.RATING,
                mark = CullingMark(3),
                onBack = {},
                onCommand = {},
                autoAdvance = true,
            )
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun flagSubmenuDark() = capture(darkTheme = true) {
        Menu { CullingSubmenuItems(CullingSubmenu.FLAG, CullingMark(flag = CullingFlag.PICK), {}, {}) }
    }

    @Test
    fun pills() = capture {
        Column(Modifier.background(Color.Black).padding(16.dp)) {
            CullingMarkPill(CullingMark(4, CullingFlag.PICK))
            CullingMarkPill(CullingMark(1, CullingFlag.REJECT), Modifier.padding(top = 8.dp))
            CullingMarkPill(CullingMark(5), Modifier.padding(top = 8.dp))
        }
    }

    @Test
    fun feedbackStars() = capture {
        Box(Modifier.size(FEEDBACK_SIZE.dp)) {
            CullingFeedbackOverlay(CullingFeedback(1, CullingCommand.Rate(3), 1), {}, Modifier.size(FEEDBACK_SIZE.dp))
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun feedbackPickDark() = capture(darkTheme = true) {
        Box(Modifier.size(FEEDBACK_SIZE.dp)) {
            CullingFeedbackOverlay(
                CullingFeedback(1, CullingCommand.Flag(CullingFlag.PICK), count = 4),
                {},
                Modifier.size(FEEDBACK_SIZE.dp),
            )
        }
    }

    private companion object {
        const val MENU_WIDTH = 240
        const val FEEDBACK_SIZE = 240
    }
}
