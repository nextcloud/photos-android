/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The backup screen in each state and "Not backed up yet" (SPEC §7.18.6). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BackupOverviewScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val camera = BackupFolder(relativePath = "DCIM/Camera/", name = "Camera", enabled = true)
    private val screenshots = BackupFolder(
        relativePath = "Pictures/Screenshots/",
        name = "Screenshots",
        enabled = true,
        remotePath = "/Photos/Screenshots",
    )
    private val settings = BackupSettings(wanted = true, setUp = true, folders = listOf(camera, screenshots))

    private fun state(
        status: BackupStatus?,
        counts: BackupCounts = BackupCounts(backedUp = 1180, onServer = 2034, waiting = 12),
        failed: List<BackupLedgerItem> = emptyList(),
        settings: BackupSettings = this.settings,
        engineAvailable: Boolean = true,
        lastRun: Long? = NOW - 25 * MINUTE,
    ) = BackupOverviewState(
        loaded = true,
        settings = settings,
        engineAvailable = engineAvailable,
        permission = MediaPermissionState(MediaAccess.FULL, location = true),
        status = status,
        counts = counts,
        failed = failed,
        folders = listOf(
            FolderSummary("external_primary:DCIM/Camera/", "Camera", "/InstantUpload/Camera", counts),
            FolderSummary(
                "external_primary:Pictures/Screenshots/",
                "Screenshots",
                "/Photos/Screenshots",
                BackupCounts(backedUp = 311),
            ),
        ),
        lastRun = lastRun,
        nextCheck = NOW + 3 * HOUR,
        now = NOW,
    )

    private fun item(
        id: Long,
        state: BackupState = BackupState.QUEUED,
        error: UploadError? = null,
        video: Boolean = false,
    ) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_20261215_1200${id.toString().padStart(2, '0')}.${if (video) "mp4" else "jpg"}",
        mimeType = if (video) "video/mp4" else "image/jpeg",
        video = video,
        size = 1,
        dateTaken = NOW - id * MINUTE,
        dateModified = (NOW - id * MINUTE) / 1000,
        dateAdded = 0,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = state,
        remotePath = null,
        lastError = error?.name,
        firstSeen = 0,
        updatedAt = 0,
        rowId = id,
    )

    private val failed = listOf(
        item(1, BackupState.FAILED, UploadError.REJECTED),
        item(2, BackupState.FAILED, UploadError.SOURCE_UNREADABLE, video = true),
    )

    @Test
    fun upToDate() = capture {
        BackupOverviewScreen(
            state(BackupStatus(BackupPhase.UP_TO_DATE), counts = BackupCounts(backedUp = 1180, onServer = 2034)),
            BackupOverviewActions(),
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun upToDateDark() = capture(dark = true) {
        BackupOverviewScreen(
            state(BackupStatus(BackupPhase.UP_TO_DATE), counts = BackupCounts(backedUp = 1180, onServer = 2034)),
            BackupOverviewActions(),
        )
    }

    @Test
    fun uploading() = capture {
        BackupOverviewScreen(
            state(
                BackupStatus(
                    BackupPhase.UPLOADING,
                    done = 11,
                    total = 340,
                    bytesDone = 40,
                    bytesTotal = 1000,
                    current = "IMG_20261215_120000.jpg",
                ),
                counts = BackupCounts(backedUp = 1180, onServer = 2034, waiting = 329),
            ),
            BackupOverviewActions(),
        )
    }

    @Test
    @Config(fontScale = 2.0f)
    fun uploadingLargeFont() = capture {
        BackupOverviewScreen(
            state(BackupStatus(BackupPhase.UPLOADING, done = 11, total = 340, current = "IMG_20261215_120000.jpg")),
            BackupOverviewActions(),
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun waitingForWifiDark() = capture(dark = true) {
        BackupOverviewScreen(state(BackupStatus(BackupPhase.WAITING_FOR_WIFI, total = 12)), BackupOverviewActions())
    }

    @Test
    fun waitingForCharging() = capture {
        BackupOverviewScreen(state(BackupStatus(BackupPhase.WAITING_FOR_CHARGING)), BackupOverviewActions())
    }

    @Test
    fun paused() = capture {
        BackupOverviewScreen(
            state(BackupStatus(BackupPhase.PAUSED, total = 12), settings = settings.copy(paused = true)),
            BackupOverviewActions(),
        )
    }

    @Test
    fun failedItems() = capture {
        BackupOverviewScreen(
            state(
                BackupStatus(BackupPhase.QUOTA),
                counts = BackupCounts(backedUp = 1180, onServer = 2034, waiting = 10, failed = 2, skipped = 120),
                failed = failed,
            ),
            BackupOverviewActions(),
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun failedItemsDark() = capture(dark = true) {
        BackupOverviewScreen(
            state(
                BackupStatus(BackupPhase.WAITING, total = 10),
                counts = BackupCounts(backedUp = 1180, onServer = 2034, waiting = 10, failed = 2),
                failed = failed,
            ),
            BackupOverviewActions(),
        )
    }

    @Test
    @Config(fontScale = 2.0f)
    fun failedItemsLargeFont() = capture {
        BackupOverviewScreen(
            state(
                BackupStatus(BackupPhase.WAITING, total = 10),
                counts = BackupCounts(backedUp = 1180, onServer = 2034, waiting = 10, failed = 2),
                failed = failed,
            ),
            BackupOverviewActions(),
        )
    }

    @Test
    fun off() = capture {
        BackupOverviewScreen(
            state(
                BackupStatus(BackupPhase.OFF),
                counts = BackupCounts(),
                settings = settings.copy(wanted = false),
                lastRun = null,
            ),
            BackupOverviewActions(),
        )
    }

    @Test
    fun laterVersion() = capture {
        BackupOverviewScreen(
            state(null, counts = BackupCounts(), engineAvailable = false, lastRun = null),
            BackupOverviewActions(),
        )
    }

    @Test
    fun managedOff() = capture {
        BackupOverviewScreen(state(null).copy(managedOff = true), BackupOverviewActions())
    }

    private val thumbnails = DeviceThumbnail { item, modifier ->
        Box(modifier.background(COLORS[(item.rowId % COLORS.size).toInt()]))
    }

    private val waiting = listOf(
        item(3, BackupState.UPLOADING),
        item(4),
        item(5, video = true),
        item(1, BackupState.FAILED, UploadError.REJECTED),
        item(6),
        item(7, BackupState.PENDING),
        item(8),
    )

    @Test
    fun notBackedUp() = capture {
        NotBackedUpScreen(NotBackedUpState(true, waiting, canBackUp = true), thumbnails, {}, {}, {})
    }

    @Test
    @Config(qualifiers = "+night")
    fun notBackedUpDark() = capture(dark = true) {
        NotBackedUpScreen(NotBackedUpState(true, waiting, canBackUp = true), thumbnails, {}, {}, {})
    }

    @Test
    @Config(fontScale = 2.0f)
    fun notBackedUpLargeFont() = capture {
        NotBackedUpScreen(NotBackedUpState(true, waiting, canBackUp = true), thumbnails, {}, {}, {})
    }

    @Test
    fun notBackedUpEmpty() = capture {
        NotBackedUpScreen(NotBackedUpState(true, emptyList(), canBackUp = true), thumbnails, {}, {}, {})
    }

    private fun capture(dark: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = dark) { content() } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private companion object {
        const val NOW = 1_797_336_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        val COLORS = listOf(Color(0xFF8DB596), Color(0xFFE5B769), Color(0xFF6C8EBF), Color(0xFFC97B84))
    }
}
