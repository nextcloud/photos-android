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
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.testing.testAccount
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class HomeScreenScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val account = testAccount()

    @Test
    fun light() = capture(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun dark() = capture(darkTheme = true)

    @Test
    @Config(fontScale = 2.0f)
    fun largeFont() = capture(darkTheme = false)

    @Test
    fun needsLogin() = capture(darkTheme = false, needsLogin = true)

    private fun capture(darkTheme: Boolean, needsLogin: Boolean = false) {
        composeRule.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                HomeScreen(account, listOf(account), onSwitchAccount = {}, onAddAccount = {}, needsLogin = needsLogin)
            }
        }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }
}
