/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.OpenWithActivity
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * "Open with" from another app end to end (SPEC §7.24): an app opens a photo with Nextcloud Photos, the local viewer
 * shows it, and "Upload to Nextcloud" puts it on the server.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OpenWithTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "opened-${System.currentTimeMillis()}.jpg"

    @After
    fun tearDown() = TestServer.delete(name)

    @Test
    fun openedPhotoIsShownAndUploaded() {
        ActivityScenario.launch<MainActivity>(
            Intent(
                Intent.ACTION_VIEW,
                TestServer.loginLink(TestServer.url),
            ).setClass(context, MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
            compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
            compose.skipBackupOffer()
            compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)
        }

        val view = Intent(Intent.ACTION_VIEW)
            .setClass(context, OpenWithActivity::class.java)
            .setDataAndType(localPhoto(), "image/jpeg")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ActivityScenario.launch<OpenWithActivity>(view).use {
            compose.waitUntilAtLeastOneExists(hasText(name), TIMEOUT)
            compose.onNode(hasContentDescription("Upload to Nextcloud")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Upload 1 item"), TIMEOUT)
            compose.onNode(hasText("Upload") and hasClickAction()).performClick()
            eventually(UPLOAD_TIMEOUT) { name in TestServer.photosFolder() }
        }
    }

    /** A JPEG in the app's cache, as another app would hand it over: a content URI with read access. */
    private fun localPhoto() = File(context.cacheDir, "diagnostics").let { dir ->
        dir.mkdirs()
        val file = File(dir, name)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val UPLOAD_TIMEOUT = 120_000L
        const val SIZE = 64
        const val QUALITY = 90
    }
}
