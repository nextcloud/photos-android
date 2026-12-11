/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.network.CertificateDetails
import com.nextcloud.photos.core.testing.checkTvAccessibility
import com.nextcloud.photos.core.testing.testAccount
import com.nextcloud.photos.tv.home.TvHomeActions
import com.nextcloud.photos.tv.home.TvHomeScreen
import com.nextcloud.photos.tv.home.TvHomeUiState
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.TvImages
import com.nextcloud.photos.tv.login.TvLoginActions
import com.nextcloud.photos.tv.login.TvLoginScreen
import com.nextcloud.photos.tv.login.TvLoginStep
import com.nextcloud.photos.tv.login.TvLoginUiState
import com.nextcloud.photos.tv.ui.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate

/** The TV's login and Home (SPEC §9) on a 1080p TV. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class TvScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(
        Color(0xFF1E88E5) to Color(0xFFFFC107),
        Color(0xFF43A047) to Color(0xFF00ACC1),
        Color(0xFFE53935) to Color(0xFF8E24AA),
        Color(0xFFFB8C00) to Color(0xFF3949AB),
    )

    /** Photos drawn as gradients, a different one per file. */
    private val images = TvImages { fileId, _, _, _, _, modifier ->
        val (start, end) = colors[(fileId % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(start, end))))
    }

    private fun entry(id: Long, favorite: Boolean = false, video: Boolean = false) = TimelineEntry(
        fileId = id,
        captureTime = Instant.parse("2025-06-0${id % 9 + 1}T12:00:00Z").epochSecond,
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = favorite,
        isLivePhoto = false,
        blurHash = null,
        durationMs = if (video) 83_000 else null,
    )

    private val home = TvHomeUiState(
        account = testAccount(1),
        memories = listOf(
            Memory("y3", MemoryKind.YearsAgo(3), LocalDate.of(2023, 12, 10), LocalDate.of(2023, 12, 10), 1, listOf(1)),
            Memory("r", MemoryKind.YearRecap(2025), LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), 2, listOf(2)),
            Memory(
                "t",
                MemoryKind.Trip(listOf("Lisbon", "Porto")),
                LocalDate.of(2025, 5, 3),
                LocalDate.of(2025, 5, 9),
                3,
                listOf(3),
            ),
        ),
        favorites = (1L..6L).map { entry(it, favorite = true) },
        albums = listOf(
            Album(1, "Lisbon 2025", itemCount = 48, cover = AlbumCover(5)),
            Album(2, "Garden", itemCount = 12),
        ),
        sharedAlbums = listOf(
            Album(3, "Family", itemCount = 230, cover = AlbumCover(6), owner = AlbumOwner("bob", "Bob")),
        ),
        recent = listOf(entry(7, video = true)) + (8L..12L).map { entry(it) },
        loaded = true,
    )

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { TvTheme { CompositionLocalProvider(LocalTvImages provides images) { content() } } }
    }

    /** TV buttons take the remote's OK, not touches. */
    private fun SemanticsNodeInteraction.pressOk() {
        requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    @Test
    fun loginAddress() {
        show { TvLoginScreen(TvLoginUiState(address = "cloud.example.com"), null, TvLoginActions()) }
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun loginQrCode() {
        val step = TvLoginStep.Waiting("https://cloud.example.com/index.php/login/v2/flow/abcdef", "cloud.example.com")
        show { TvLoginScreen(TvLoginUiState(step = step), null, TvLoginActions()) }
        compose.onNodeWithText("2. Log in to cloud.example.com and allow access").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun loginCertificate() {
        val certificate = CertificateDetails(
            "CN=cloud.example.com",
            "CN=cloud.example.com",
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2027-01-01T00:00:00Z"),
            "AB:CD:EF:01:23:45:67:89",
        )
        var trusted: Boolean? = null
        show {
            TvLoginScreen(
                TvLoginUiState(step = TvLoginStep.Connecting),
                certificate,
                TvLoginActions(onCertificate = { trusted = it }),
            )
        }
        compose.onNodeWithText("Trust").pressOk()
        assertTrue(trusted == true)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun homeShelves() {
        show { TvHomeScreen(home, TvHomeActions()) }
        compose.onNodeWithText("3 years ago").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun homeFirstSync() {
        val syncing = TvHomeUiState(account = testAccount(1), sync = SyncStatus(running = true))
        show { TvHomeScreen(syncing, TvHomeActions()) }
        compose.onNodeWithText("Getting your photos…").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun albumsTab() {
        show { TvHomeScreen(home, TvHomeActions(), initialTab = 1) }
        compose.onNodeWithContentDescription("Lisbon 2025, 48 photos").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }

    @Test
    fun settingsAndLogOut() {
        var loggedOut = false
        show { TvHomeScreen(home, TvHomeActions(onLogOut = { loggedOut = true }), initialTab = 3) }
        compose.onNodeWithText("Log out").pressOk()
        compose.onNodeWithText("Log out of this TV?").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
        compose.onNodeWithText("Log out").pressOk()
        assertTrue(loggedOut)
    }

    @Test
    fun settingsAccounts() {
        var shown: AccountId? = null
        var adding = false
        val two = home.copy(accounts = listOf(testAccount(1), testAccount(2, server = "https://family.example.org")))
        show {
            TvHomeScreen(
                two,
                TvHomeActions(onSwitchAccount = { shown = it }, onAddAccount = { adding = true }),
                initialTab = 3,
            )
        }
        compose.onNodeWithContentDescription("User 1 on cloud.example.com, shown now").assertExists()
        compose.onNodeWithContentDescription("User 2 on family.example.org, show this account").pressOk()
        assertEquals(testAccount(2).id, shown)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
        compose.onNodeWithText("Add account").pressOk()
        assertTrue(adding)
    }

    @Test
    fun loginToAddAnAccount() {
        var cancelled = false
        show { TvLoginScreen(TvLoginUiState(), null, TvLoginActions(onCancel = { cancelled = true })) }
        compose.onNodeWithText("Cancel").pressOk()
        assertTrue(cancelled)
        compose.onRoot().captureRoboImage()
        compose.checkTvAccessibility()
    }
}
