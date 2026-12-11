/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The quick share sheet (SH-4): before (with shared photos left out), while working, with the link, and where no link
 * may be made or the device is offline; light and dark.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1000dp-xxhdpi")
class QuickShareScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val ready = QuickShareUiState(
        status = QuickShareUiState.Status.READY,
        title = "Shared on 7 Dec 2026",
        own = 12,
        notOwn = 2,
    )

    private val done = ready.copy(
        status = QuickShareUiState.Status.DONE,
        albumName = "Shared on 7 Dec 2026 (2)",
        link = "https://cloud.example.com/index.php/apps/photos/public/Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56",
    )

    private fun sheet(state: QuickShareUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    QuickShareContent(state)
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun ready() = sheet(ready)

    @Test
    @Config(qualifiers = "+night")
    fun readyDark() = sheet(ready, darkTheme = true)

    @Test
    fun working() = sheet(ready.copy(status = QuickShareUiState.Status.WORKING, done = 5))

    @Test
    fun linkCreated() = sheet(done)

    @Test
    @Config(qualifiers = "+night")
    fun linkCreatedDark() = sheet(done.copy(unencrypted = true), darkTheme = true)

    @Test
    fun linksNeedProtection() = sheet(ready.copy(availability = PublicLinkAvailability.PROTECTION_REQUIRED))

    @Test
    @Config(qualifiers = "+night")
    fun offlineDark() = sheet(ready.copy(online = false, notOwn = 0), darkTheme = true)

    @Test
    fun onlySharedPhotos() = sheet(ready.copy(own = 0, notOwn = 3))
}
