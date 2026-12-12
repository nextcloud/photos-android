/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.extras.WeeklyPromptConfig
import com.nextcloud.photos.core.data.offline.OfflineAlbum
import com.nextcloud.photos.core.data.offline.OfflineProgress
import com.nextcloud.photos.core.data.offline.OfflineUsage
import com.nextcloud.photos.core.data.wallpaper.WallpaperTarget
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.model.PushTransportKind
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.notifications.daily.PhotoOfTheDayConfig
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val own = Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    private val sso =
        Account(AccountId("2"), AccountKind.SSO, "https://work.example.com", "bob", "bob", "Bob", "bob@work")

    @Test
    fun settings() = capture {
        SettingsScreen(
            state = SettingsUiState(accounts = listOf(own, sso), current = own),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsDark() = capture(darkTheme = true) {
        SettingsScreen(
            state = SettingsUiState(accounts = listOf(own), current = own),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
        )
    }

    /** Weekly photo prompts on with the weekend reminder (SPEC §8). */
    @Test
    fun settingsWithWeeklyPrompts() = capture {
        SettingsScreen(
            state = SettingsUiState(accounts = listOf(own), current = own),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
            prompts = WeeklyPromptRow(WeeklyPromptConfig(enabled = true, reminders = true)),
        )
    }

    /** The family library's row with its folder (SPEC §8). */
    @Test
    fun settingsWithFamilyLibrary() = capture {
        SettingsScreen(
            state = SettingsUiState(accounts = listOf(own), current = own),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
            family = FamilyLibraryRow("Family"),
        )
    }

    /** The wallpaper changes daily from an album (SPEC §7.22): the row with Stop. */
    @Test
    fun settingsWithWallpaper() = capture {
        SettingsScreen(
            state = SettingsUiState(accounts = listOf(own), current = own),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
            wallpaper = WallpaperRow("Summer 2025", WallpaperTarget.BOTH) {},
        )
    }

    /** App lock on (SPEC §7.25): when it locks and "Hide in recent apps"; tall, so the Privacy section shows. */
    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun appLock() = capture { AppLockSettings() }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-night-xxhdpi")
    fun appLockDark() = capture(darkTheme = true) { AppLockSettings() }

    @Composable
    private fun AppLockSettings() = SettingsScreen(
        state = SettingsUiState(
            settings = AppSettings(appLock = true, appLockTimeout = AppLockTimeout.FIVE_MINUTES),
            accounts = listOf(own),
            current = own,
        ),
        onBack = {},
        onOpenAccounts = {},
        onOpenServerInfo = {},
        onOpenAbout = {},
        onThemeSelected = {},
        onColorsSelected = {},
        onExportDiagnostics = {},
    )

    /** "Recognize what's in photos" on (SR-7, Google Play build): the Search section with how far it got. */
    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun recognizeContent() = capture { RecognizeContentSettings() }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-night-xxhdpi")
    fun recognizeContentDark() = capture(darkTheme = true) { RecognizeContentSettings() }

    @Composable
    private fun RecognizeContentSettings() = SettingsScreen(
        state = SettingsUiState(
            settings = AppSettings(recognizeContent = true),
            accounts = listOf(own),
            current = own,
            labeling = LabelingUiState(enabled = true, labeled = 1234, total = 5678),
        ),
        onBack = {},
        onOpenAccounts = {},
        onOpenServerInfo = {},
        onOpenAbout = {},
        onThemeSelected = {},
        onColorsSelected = {},
        onExportDiagnostics = {},
    )

    /** Settings › Notifications (SPEC §7.21): off, the server's On this day, push per account (Google Play build). */
    @Test
    fun notifications() = capture {
        NotificationsScreen(
            state = NotificationsUiState(
                allowed = false,
                transport = PushTransportKind.FIREBASE,
                availability = PushAvailability.Ready(),
                accounts = listOf(
                    AccountPush(own.label, PushRegistrationState.REGISTERED),
                    AccountPush(sso.label, PushRegistrationState.FILES_APP_ACCOUNT),
                ),
                onThisDay = true,
                photoOfTheDay = PhotoOfTheDayConfig(enabled = true),
            ),
            onBack = {},
            onAllow = {},
            onOpenCategories = {},
            onOnThisDay = {},
            onChooseProvider = {},
        )
    }

    /** Turning on the photo of the day was refused (SPEC §8). */
    @Test
    fun notificationsPhotoOfTheDayDenied() = capture {
        NotificationsScreen(
            state = NotificationsUiState(photoOfTheDayDenied = true),
            onBack = {},
            onAllow = {},
            onOpenCategories = {},
            onOnThisDay = {},
            onChooseProvider = {},
        )
    }

    /** The server sends no On this day notification, so the switch is the app's own (ME-1, SPEC §7.21). */
    @Test
    fun notificationsOnThisDayOnDevice() = capture {
        NotificationsScreen(
            state = NotificationsUiState(onThisDay = true, onThisDayOnDevice = true),
            onBack = {},
            onAllow = {},
            onOpenCategories = {},
            onOnThisDay = {},
            onChooseProvider = {},
            // Activity in shared albums (SH-9), on by default.
            sharedAlbums = { SharedAlbumsSwitch(enabled = true, onChange = {}) },
        )
    }

    /** The F-Droid build without a UnifiedPush distributor. */
    @Test
    @Config(qualifiers = "+night")
    fun notificationsNoDistributorDark() = capture(darkTheme = true) {
        NotificationsScreen(
            state = NotificationsUiState(
                transport = PushTransportKind.UNIFIED_PUSH,
                availability = PushAvailability.NoDistributor(),
                accounts = listOf(AccountPush(own.label, PushRegistrationState.PENDING)),
            ),
            onBack = {},
            onAllow = {},
            onOpenCategories = {},
            onOnThisDay = {},
            onChooseProvider = {},
        )
    }

    @Test
    fun accounts() = capture {
        AccountsScreen(listOf(own, sso), own, onBack = {}, onSwitch = {}, onAdd = {}, onRemove = {})
    }

    @Test
    @Config(fontScale = 2.0f)
    fun accountsLargeFont() = capture {
        AccountsScreen(listOf(own, sso), own, onBack = {}, onSwitch = {}, onAdd = {}, onRemove = {})
    }

    @Test
    fun serverInfo() = capture {
        ServerInfoScreen(
            features = ServerFeatures(
                serverVersion = "33.0.11",
                photosDav = true,
                places = true,
                trashbin = true,
                systemTags = true,
            ),
            refreshing = false,
            onBack = {},
            onRefresh = {},
        )
    }

    @Test
    fun timelineFolders() = capture {
        TimelineFoldersScreen(
            state = TimelineFoldersUiState(folders = listOf("/Photos", "/InstantUpload/Camera")),
            onBack = {},
            onRemove = {},
            onAdd = {},
            onBrowse = {},
            onBrowseUp = {},
            onUseBrowsed = {},
            onCloseBrowser = {},
        )
    }

    /** The folder picker could not list the server's folders (SPEC §6.3): banner with "Try again". */
    @Test
    fun folderPickerUnreachable() = capture {
        TimelineFoldersScreen(
            state = TimelineFoldersUiState(
                folders = listOf("/Photos"),
                browser = FolderBrowser(path = "/", loading = false, failure = NetworkFailure.UNREACHABLE),
            ),
            onBack = {},
            onRemove = {},
            onAdd = {},
            onBrowse = {},
            onBrowseUp = {},
            onUseBrowsed = {},
            onCloseBrowser = {},
        )
    }

    /** Settings › Storage (SPEC §7.19): caches, offline files downloading. */
    @Test
    fun storage() = capture {
        StorageScreen(
            state = StorageUiState(
                previewBytes = 734_003_200,
                originalsBytes = 125_829_120,
                offline = OfflineUsage(wanted = 42, files = 39, bytes = 1_288_490_188, pending = 3),
                albums = listOf(OfflineAlbum(1, "Lisbon 2025", items = 30, bytes = 921_000_000)),
                progress = OfflineProgress(done = 1, total = 3),
            ),
            onBack = {},
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun storageDark() = capture(darkTheme = true) {
        StorageScreen(
            state = StorageUiState(
                previewBytes = 734_003_200,
                originalsBytes = 125_829_120,
                offline = OfflineUsage(wanted = 42, files = 39, bytes = 1_288_490_188, pending = 3),
                metered = true,
                quality = OfflineQuality.LARGE_PREVIEWS,
            ),
            onBack = {},
        )
    }

    /** With backup on: "Free up space on this phone" (SPEC §7.18.8). */
    @Test
    fun storageWithFreeUp() = capture {
        StorageScreen(state = StorageUiState(previewBytes = 0, originalsBytes = 0), onBack = {}, onOpenFreeUp = {})
    }

    /** Nothing kept offline yet: where the items will appear, no "Remove all". */
    @Test
    fun storageEmpty() = capture {
        StorageScreen(state = StorageUiState(previewBytes = 0, originalsBytes = 0), onBack = {})
    }

    @Test
    fun about() = capture { AboutScreen(appVersion = "0.1.0", onBack = {}, onOpenLicenses = {}) }

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = darkTheme) { content() } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }
}
