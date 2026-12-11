/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The locked app (SPEC §7.25). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class AppLockScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(secure: Boolean, darkTheme: Boolean = false) {
        composeRule.setContent {
            PhotosTheme(darkTheme = darkTheme) { AppLockContent(secure = secure, onUnlock = {}, onSetScreenLock = {}) }
        }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    @Test
    fun locked() = capture(secure = true)

    @Test
    @Config(qualifiers = "+night")
    fun lockedDark() = capture(secure = true, darkTheme = true)

    @Test
    fun noScreenLock() = capture(secure = false)
}
