/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Bottom bar on a phone, navigation rail on a tablet (SPEC §6.1, §3). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainTabsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture() {
        compose.setContent { PhotosTheme { MainTabs { CollectionsScreen(onOpen = {}) } } }
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phone() = capture()

    @Test
    @Config(qualifiers = "w900dp-h1280dp-xhdpi")
    fun tablet() = capture()
}
