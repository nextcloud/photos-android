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
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumCollaborator.Type
import com.nextcloud.photos.core.model.AlbumSharing
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The album share sheet (SH-1, SH-2): shared with people and by link, searching, link not allowed; light and dark. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1400dp-xxhdpi")
class AlbumShareScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val bob = AlbumCollaborator("bob", "Bob Example", Type.USER)
    private val family = AlbumCollaborator("family", "Family", Type.GROUP)
    private val link = AlbumCollaborator("Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56", "Public link", Type.LINK)

    private val shared = AlbumShareUiState(
        albumName = "Lisbon 2025",
        status = AlbumShareUiState.Status.READY,
        sharing = AlbumSharing(listOf(bob, family, link)),
        link = "https://cloud.example.com/index.php/apps/photos/public/Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56",
    )

    private fun sheet(state: AlbumShareUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    AlbumShareContent(state, AlbumShareActions())
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun sharedWithPeopleAndLink() = sheet(shared)

    @Test
    @Config(qualifiers = "+night")
    fun sharedWithPeopleAndLinkDark() = sheet(shared, darkTheme = true)

    @Test
    fun searching() = sheet(
        AlbumShareUiState(
            albumName = "Lisbon 2025",
            status = AlbumShareUiState.Status.READY,
            sharing = AlbumSharing(listOf(bob)),
            query = "fa",
            results = listOf(family, AlbumCollaborator("anna", "Anna Fabbri", Type.USER), bob),
        ),
    )

    @Test
    fun linkTurnedOffByOrganization() = sheet(
        AlbumShareUiState(
            albumName = "Lisbon 2025",
            status = AlbumShareUiState.Status.READY,
            sharing = AlbumSharing(emptyList()),
            linkAvailability = PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION,
        ),
    )

    @Test
    @Config(qualifiers = "+night")
    fun linkNeedsProtectionDark() = sheet(
        AlbumShareUiState(
            albumName = "Lisbon 2025",
            status = AlbumShareUiState.Status.READY,
            sharing = AlbumSharing(listOf(bob)),
            linkAvailability = PublicLinkAvailability.PROTECTION_REQUIRED,
            changeFailed = AlbumShareUiState.ChangeFailure.OFFLINE,
        ),
        darkTheme = true,
    )

    @Test
    fun waitingToSync() =
        sheet(AlbumShareUiState(albumName = "New album", status = AlbumShareUiState.Status.WAITING_FOR_SYNC))
}
