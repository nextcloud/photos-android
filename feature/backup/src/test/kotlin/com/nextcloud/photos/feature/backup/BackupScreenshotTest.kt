/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.backup.FilesAutoUploadFolder
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceFolder
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The backup setup steps, Settings › Backup and a folder's settings (SPEC §7.18.1, §7.18.2). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BackupScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val full = MediaPermissionState(MediaAccess.FULL, location = true)
    private val camera =
        DeviceFolder(relativePath = "DCIM/Camera/", name = "Camera", photoCount = 1204, videoCount = 37)
    private val trip = DeviceFolder(relativePath = "DCIM/Camera/Trip/", name = "Trip", photoCount = 48)
    private val screenshots =
        DeviceFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots", photoCount = 311)
    private val whatsApp = DeviceFolder(
        relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/",
        name = "WhatsApp Images",
        photoCount = 1,
    )
    private val filesCamera = FilesAutoUploadFolder("Camera", "/InstantUpload/Camera", DateSubfolders.YEAR_MONTH)

    private fun rows(settings: BackupSettings, files: FilesAutoUploadFolder? = filesCamera) = listOf(
        FolderRow(camera, settings.folder(camera), files = files),
        FolderRow(screenshots, settings.folder(screenshots)),
        FolderRow(trip, settings.folder(trip), includedIn = "Camera"),
        FolderRow(whatsApp, settings.folder(whatsApp).copy(enabled = true)),
    )

    private fun state(
        step: SetupStep = SetupStep.FOLDERS,
        settings: BackupSettings = BackupSettings(),
        permission: MediaPermissionState = full,
        files: FilesAutoUploadFolder? = filesCamera,
    ) = BackupUiState(
        settings = settings,
        permission = permission,
        folders = rows(settings, files),
        filesAppInstalled = true,
        step = step,
        exampleTime = DECEMBER_15_2026_NOON,
    )

    @Test
    fun setupIntro() = capture { BackupSetupScreen(state(SetupStep.INTRO), BackupSetupActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun setupIntroDark() = capture(dark = true) { BackupSetupScreen(state(SetupStep.INTRO), BackupSetupActions()) }

    @Test
    @Config(fontScale = 2.0f)
    fun setupIntroLargeFont() = capture { BackupSetupScreen(state(SetupStep.INTRO), BackupSetupActions()) }

    @Test
    fun setupPermission() = capture {
        BackupSetupScreen(
            state(SetupStep.PERMISSION, permission = MediaPermissionState(MediaAccess.NONE, false)),
            BackupSetupActions(),
        )
    }

    /** "Select photos" on Android 14+: explained, with "Allow all photos" and "Continue with selected photos". */
    @Test
    fun setupPermissionPartial() = capture {
        BackupSetupScreen(
            state(SetupStep.PERMISSION, permission = MediaPermissionState(MediaAccess.PARTIAL, true)),
            BackupSetupActions(),
        )
    }

    @Test
    fun setupPermissionDenied() = capture {
        BackupSetupScreen(
            state(SetupStep.PERMISSION, permission = MediaPermissionState(MediaAccess.NONE, false))
                .copy(permissionAsked = true),
            BackupSetupActions(),
        )
    }

    @Test
    fun setupFolders() = capture { BackupSetupScreen(state(), BackupSetupActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun setupFoldersDark() = capture(dark = true) { BackupSetupScreen(state(), BackupSetupActions()) }

    @Test
    @Config(fontScale = 2.0f)
    fun setupFoldersLargeFont() = capture { BackupSetupScreen(state(), BackupSetupActions()) }

    @Test
    fun setupDone() = capture { BackupSetupScreen(state(SetupStep.DONE), BackupSetupActions()) }

    private val sameAsFiles = BackupSettings(wanted = true, setUp = true).withFolder(
        BackupFolder.defaultFor(camera).copy(dateSubfolders = DateSubfolders.YEAR_MONTH, sameAsFilesApp = true),
    )

    @Test
    fun settings() = capture { BackupSettingsScreen(state(settings = sameAsFiles), BackupSettingsActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun settingsDark() = capture(dark = true) {
        BackupSettingsScreen(state(settings = sameAsFiles), BackupSettingsActions())
    }

    @Test
    fun settingsManagedOff() = capture {
        BackupSettingsScreen(state().copy(managedOff = true), BackupSettingsActions())
    }

    /** A test build with the developer switch on: the status of the run with pause and "Back up now" (§7.18.5). */
    @Test
    fun settingsRunning() = capture {
        BackupSettingsScreen(
            state(settings = sameAsFiles.copy(wanted = true)).copy(
                developerSwitch = true,
                developerEngine = true,
                engineAvailable = true,
                status = BackupStatus(
                    BackupPhase.UPLOADING,
                    done = 11,
                    total = 340,
                    current = "IMG_20261215_120000.jpg",
                ),
            ),
            BackupSettingsActions(),
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun settingsPausedDark() = capture(dark = true) {
        BackupSettingsScreen(
            state(settings = sameAsFiles.copy(wanted = true, paused = true)).copy(
                engineAvailable = true,
                status = BackupStatus(BackupPhase.PAUSED, total = 12),
            ),
            BackupSettingsActions(),
        )
    }

    private val cameraKey = folderKey(camera.volume, camera.relativePath)

    @Test
    fun folder() = capture { BackupFolderScreen(state(), cameraKey, BackupFolderActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun folderSameAsFilesDark() = capture(dark = true) {
        BackupFolderScreen(state(settings = sameAsFiles), cameraKey, BackupFolderActions())
    }

    @Test
    @Config(fontScale = 2.0f)
    fun folderLargeFont() = capture {
        BackupFolderScreen(state(settings = sameAsFiles), cameraKey, BackupFolderActions())
    }

    @Test
    fun folderPicker() = capture {
        BackupFolderScreen(
            state().copy(
                picker = RemoteFolderPicker(cameraKey, "/", listOf("/Backup", "/InstantUpload", "/Photos"), false),
            ),
            cameraKey,
            BackupFolderActions(),
        )
    }

    private fun capture(dark: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = dark) { content() } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private companion object {
        /** Mid-month noon UTC, so the example path's month is the same in every time zone. */
        const val DECEMBER_15_2026_NOON = 1_797_336_000_000L
    }
}
