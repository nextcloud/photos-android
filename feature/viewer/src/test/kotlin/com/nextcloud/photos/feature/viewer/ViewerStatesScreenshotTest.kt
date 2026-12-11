/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.OfflineBanner
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A video that could not be loaded, under the offline banner, on the viewer's black background (SPEC §6.3). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ViewerStatesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(darkTheme: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Column {
                        OfflineBanner()
                        VideoUnavailable(onRetry = {})
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun videoUnavailableOffline() = capture(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun videoUnavailableOfflineDark() = capture(darkTheme = true)
}
