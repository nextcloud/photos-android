/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.video

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A video made on the device (time-lapse, year in review): progress, then Share…, Save and Save to Nextcloud. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class VideoExportDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<String>()

    private fun show(state: VideoExportState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                VideoExportDialog(
                    state = state,
                    onShare = { actions += "share" },
                    onSave = { actions += "save" },
                    onSaveToNextcloud = { actions += "nextcloud" },
                    onClose = { actions += "close" },
                    details = "1080p",
                )
            }
        }
    }

    @Test
    fun running() {
        show(VideoExportState.Running(0.4f))
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("close"), actions)
    }

    @Test
    fun done() {
        show(VideoExportState.Done(File("Lisbon 2014–2025.mp4")))
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Share…").performClick()
        compose.onNodeWithText("Save to device").performClick()
        compose.onNodeWithText("Save to Nextcloud").performClick()
        assertEquals(listOf("share", "save", "nextcloud"), actions)
    }

    @Test
    @Config(qualifiers = "+night")
    fun uploadingDark() {
        show(VideoExportState.Done(File("Lisbon.mp4"), saved = true, uploadingTo = "/Photos"), darkTheme = true)
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Save to Nextcloud").assertDoesNotExist()
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("Lisbon 2014–2025.mp4", VideoExportViewModel.fileName("Lisbon 2014–2025"))
        assertEquals("a-b-c.mp4", VideoExportViewModel.fileName("a/b:c"))
        assertEquals("Video.mp4", VideoExportViewModel.fileName("  "))
    }
}
