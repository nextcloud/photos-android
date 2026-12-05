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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.ShareActivity
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Manual upload end to end through the share target (SPEC §7.17; the photo picker cannot be driven by a test): another
 * app shares a photo, the sheet uploads it to the upload folder, and it arrives on the server.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareUploadTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "shared-${System.currentTimeMillis()}.jpg"

    @After
    fun tearDown() = TestServer.delete(name)

    @Test
    fun sharedPhotoIsUploadedToTheUploadFolder() {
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

        val share = Intent(Intent.ACTION_SEND)
            .setClass(context, ShareActivity::class.java)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, sharedPhoto())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ActivityScenario.launch<ShareActivity>(share).use {
            compose.waitUntilAtLeastOneExists(hasText("Upload 1 item"), TIMEOUT)
            compose.onNode(hasText("Upload") and hasClickAction()).performClick()
            eventually(UPLOAD_TIMEOUT) { name in TestServer.photosFolder() }
        }
    }

    /** A JPEG in the app's cache, shared through its FileProvider as another app would share a content URI. */
    private fun sharedPhoto() = File(context.cacheDir, "diagnostics").let { dir ->
        dir.mkdirs()
        val file = File(dir, name)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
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
