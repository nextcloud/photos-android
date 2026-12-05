/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.UploadSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class UploadScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val sheet = UploadSheetState(
        uris = listOf("a", "b", "c"),
        photos = 2,
        videos = 1,
        accounts = previewAccounts,
        account = previewAccounts.first(),
        folder = "/Photos",
        copy = true,
    )

    @Test
    fun sheetWithAccountChoice() = capture { UploadSheetContent(sheet, UploadSheetActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun sheetWithAccountChoiceDark() = capture(darkTheme = true) { UploadSheetContent(sheet, UploadSheetActions()) }

    @Test
    fun sheetOneAccountAdding() = capture {
        UploadSheetContent(
            sheet.copy(accounts = previewAccounts.take(1), photos = 1, videos = 0, uris = listOf("a"), adding = true),
            UploadSheetActions(),
        )
    }

    @Test
    fun uploads() = capture { UploadsScreen(previewUploads, onBack = {}, actions = UploadsActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun uploadsDark() = capture(darkTheme = true) {
        UploadsScreen(previewUploads, onBack = {}, actions = UploadsActions())
    }

    @Test
    fun uploadsEmpty() = capture { UploadsScreen(emptyList(), onBack = {}, actions = UploadsActions()) }

    @Test
    fun topBarIndicator() = capture {
        Row {
            TransfersIndicator(UploadSummary(active = 3, totalBytes = 100, uploadedBytes = 40), onClick = {})
            TransfersIndicator(UploadSummary(failed = 1), onClick = {})
            UploadMenuButton(onPhotos = {}, onFiles = {})
        }
    }

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { content() } } }
        composeRule.onRoot().captureRoboImage()
    }
}
