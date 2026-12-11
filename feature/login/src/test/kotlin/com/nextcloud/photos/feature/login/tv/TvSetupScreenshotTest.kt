/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login.tv

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.tv.TvLoginLink
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.testing.testAccount
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Set up a TV (SPEC §9): the question and what to do next. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xxhdpi")
class TvSetupScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(step: TvSetupStep) {
        compose.setContent {
            PhotosTheme {
                TvSetupScreen(TvSetupUiState(step), onScanned = {}, onConfirm = {}, onScanAgain = {}, onClose = {})
            }
        }
    }

    @Test
    fun signInTheLivingRoomTv() {
        val link = TvLoginLink("https://cloud.example.com/index.php/login/v2/flow/abc", "Living room TV")
        show(TvSetupStep.Confirm(link, testAccount(1)))
        compose.onNodeWithText("Sign in Living room TV?").assertExists()
        compose.onNode(isDialog()).captureRoboImage()
    }

    @Test
    fun allowInTheBrowser() {
        show(TvSetupStep.Opened)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
