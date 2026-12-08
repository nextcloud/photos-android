/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.core.backup.MediaPermissions
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backup step after the first login, end to end on an emulator (SPEC §7.18.1, §7.18.2): media permissions
 * granted as `pm grant` does, a photo in DCIM/Camera, "Start backup", Camera on by default with the Files app's
 * default folder /InstantUpload/Camera, "Save", and Settings › Backup. Backup itself is not in yet, so nothing may
 * arrive on the server. The system permission dialog is the platform's and stays on the manual test plan.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupSetupTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "IMG_e2e_backup_${System.currentTimeMillis()}.jpg"
    private var photo: Uri? = null

    @Before
    fun setUp() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        MediaPermissions.requested().forEach { automation.grantRuntimePermission(context.packageName, it) }
        grantNotificationPermission()
        photo = cameraPhoto()
    }

    @After
    fun tearDown() {
        photo?.let { runCatching { context.contentResolver.delete(it, null, null) } }
    }

    @Test
    fun setupStoresTheChoicesAndUploadsNothing() {
        ActivityScenario.launch<MainActivity>(
            Intent(
                Intent.ACTION_VIEW,
                TestServer.loginLink(TestServer.url),
            ).setClass(context, MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
            compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()

            compose.waitUntilAtLeastOneExists(hasText(BACKUP_OFFER), TIMEOUT)
            compose.onNode(hasText("Start backup")).performClick()

            // Access is granted already, so the folders show at once: Camera on, to Files' default folder.
            compose.waitUntilAtLeastOneExists(hasText("Folders to back up"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("To /InstantUpload/Camera", substring = true), TIMEOUT)
            compose.onNode(hasText("Save")).performClick()

            compose.waitUntilAtLeastOneExists(hasText("Your choices are saved"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(
                hasText("Backup will start in a later version", substring = true),
                TIMEOUT,
            )
            compose.onNode(hasText("Done")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)

            compose.onNode(hasContentDescription("Settings")).performClick()
            // The row is below the fold of the settings list on a phone.
            compose.waitUntilAtLeastOneExists(hasScrollAction(), TIMEOUT)
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Backup"))
            compose.onNode(hasText("Backup")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Back up this phone"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("To /InstantUpload/Camera", substring = true), TIMEOUT)
        }
        assertFalse("Nothing is uploaded yet", TestServer.exists("/InstantUpload/Camera/$name"))
    }

    /** A photo in DCIM/Camera, as the camera app would write it. */
    private fun cameraPhoto(): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        return uri
    }

    private companion object {
        const val TIMEOUT = 30_000L
        const val SIZE = 64
        const val QUALITY = 90
    }
}
