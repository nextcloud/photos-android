/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.PartnerSettings
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Partner sharing (SH-8): folders to add, one added, one no longer shared; empty; failure. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PartnerSharingScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val anna = ReceivedShare("/Anna's photos", isFolder = true, shareType = 0, "anna", "Anna Example")
    private val family = ReceivedShare("/Family", isFolder = true, shareType = 1, "ben", "Ben Example")

    private val withPartner = PartnerSharingUiState(
        settings = PartnerSettings(
            listOf(PartnerFolder(anna.path, "anna", "Anna Example"), PartnerFolder("/Old trip", "carl", "Carl")),
        ),
        candidates = listOf(anna, family),
        loaded = true,
        canShareOwn = true,
    )

    private fun screen(state: PartnerSharingUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                PartnerSharingScreen(
                    state = state,
                    onBack = {},
                    onIncluded = { _, _ -> },
                    onRemove = {},
                    onShownInLibrary = {},
                    onShareOwn = {}.takeIf { state.canShareOwn },
                    onRetry = {},
                )
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun partners() = screen(withPartner)

    @Test
    @Config(qualifiers = "+night")
    fun partnersDark() = screen(withPartner.copy(settings = withPartner.settings.copy(showInLibrary = false)), true)

    @Test
    fun nothingShared() = screen(PartnerSharingUiState(loaded = true))

    @Test
    fun loading() = screen(PartnerSharingUiState())

    @Test
    fun offline() = screen(PartnerSharingUiState(loaded = true, failure = NetworkFailure.UNREACHABLE))
}
