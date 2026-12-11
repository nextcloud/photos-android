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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.FreeUpCandidate
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpPlan
import com.nextcloud.photos.core.model.FreeUpProgress
import com.nextcloud.photos.core.model.FreeUpTally
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Free up space on this phone" in its steps, the review, and the offers on the backup screen (SPEC §7.18.8). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FreeUpScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val thumbnails = DeviceThumbnail { item, modifier ->
        Box(modifier.background(COLORS[(item.rowId % COLORS.size).toInt()]))
    }

    private fun item(id: Long, video: Boolean = false) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_2025$id.${if (video) "mp4" else "jpg"}",
        mimeType = if (video) "video/mp4" else "image/jpeg",
        video = video,
        size = SIZE,
        dateTaken = NOW - id * DAY,
        dateModified = 0,
        dateAdded = 0,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = BackupState.UPLOADED,
        remotePath = "/InstantUpload/Camera/IMG_2025$id.jpg",
        firstSeen = 0,
        updatedAt = 0,
        rowId = id,
    )

    private val candidates = (1L..24L).map {
        FreeUpCandidate(item(it, video = it % 5 == 0L), bytes = SIZE * (1 + it % 3), takenAt = NOW - it * DAY)
    }

    private val kept = mapOf(
        FreeUpKeepReason.FAVORITE to FreeUpTally(12, 48_000_000),
        FreeUpKeepReason.RECENT to FreeUpTally(87, 412_000_000),
        FreeUpKeepReason.NOT_VERIFIED to FreeUpTally(2, 9_000_000),
    )

    private val ready = FreeUpState(phase = FreeUpPhase.READY, plan = FreeUpPlan(candidates, kept))

    @Test
    fun ready() = capture { FreeUpScreen(ready, thumbnails, FreeUpActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun readyDark() = capture(dark = true) { FreeUpScreen(ready, thumbnails, FreeUpActions()) }

    @Test
    @Config(fontScale = 2.0f)
    fun readyLargeFont() = capture { FreeUpScreen(ready, thumbnails, FreeUpActions()) }

    @Test
    fun readyWithKeptPhotos() = capture {
        FreeUpScreen(ready.copy(kept = setOf(1L, 3L), trash = false), thumbnails, FreeUpActions())
    }

    @Test
    fun review() = capture { FreeUpReviewScreen(ready.copy(kept = setOf(2L, 7L)), thumbnails, FreeUpActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun reviewDark() = capture(dark = true) {
        FreeUpReviewScreen(ready.copy(kept = setOf(2L, 7L)), thumbnails, FreeUpActions())
    }

    @Test
    @Config(fontScale = 2.0f)
    fun reviewLargeFont() = capture { FreeUpReviewScreen(ready, thumbnails, FreeUpActions()) }

    @Test
    fun nothing() = capture {
        FreeUpScreen(ready.copy(plan = FreeUpPlan(emptyList(), kept)), thumbnails, FreeUpActions())
    }

    @Test
    fun checking() = capture {
        FreeUpScreen(
            FreeUpState(phase = FreeUpPhase.RECHECKING, progress = FreeUpProgress.Hashing(120, 1234)),
            thumbnails,
            FreeUpActions(),
        )
    }

    @Test
    fun done() = capture {
        FreeUpScreen(
            FreeUpState(phase = FreeUpPhase.DONE, result = FreeUpResult(1230, 3_100_000_000, changed = 3)),
            thumbnails,
            FreeUpActions(),
        )
    }

    @Test
    @Config(qualifiers = "+night")
    fun doneDark() = capture(dark = true) {
        FreeUpScreen(
            FreeUpState(phase = FreeUpPhase.DONE, result = FreeUpResult(1230, 3_100_000_000, changed = 3)),
            thumbnails,
            FreeUpActions(),
        )
    }

    @Test
    fun failed() = capture { FreeUpScreen(FreeUpState(phase = FreeUpPhase.FAILED), thumbnails, FreeUpActions()) }

    @Test
    fun partialAccess() = capture {
        FreeUpScreen(
            FreeUpState(phase = FreeUpPhase.UNAVAILABLE, unavailable = FreeUpUnavailable.PARTIAL_ACCESS),
            thumbnails,
            FreeUpActions(),
        )
    }

    private val overview = BackupOverviewState(
        loaded = true,
        settings = BackupSettings(wanted = true, setUp = true),
        engineAvailable = true,
        permission = MediaPermissionState(MediaAccess.FULL, location = true),
        status = BackupStatus(BackupPhase.UP_TO_DATE),
        counts = BackupCounts(backedUp = 1180, onServer = 2034),
        lastRun = NOW - DAY / 24,
        now = NOW,
        freeUp = FreeUpEstimate(1234, 3_200_000_000),
    )

    /** The backup screen offers it while the backup is up to date. */
    @Test
    fun backupScreenOffer() = capture { BackupOverviewScreen(overview, BackupOverviewActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun backupScreenOfferDark() = capture(dark = true) { BackupOverviewScreen(overview, BackupOverviewActions()) }

    @Test
    @Config(fontScale = 2.0f)
    fun backupScreenOfferLargeFont() = capture { BackupOverviewScreen(overview, BackupOverviewActions()) }

    private fun capture(dark: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = dark) { content() } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private companion object {
        const val NOW = 1_797_336_000_000L
        const val DAY = 86_400_000L
        const val SIZE = 3_400_000L
        val COLORS = listOf(Color(0xFF8DB596), Color(0xFFE5B769), Color(0xFF6C8EBF), Color(0xFFC97B84))
    }
}
