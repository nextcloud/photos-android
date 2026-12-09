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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.core.backup.BackupEngine
import com.nextcloud.photos.core.backup.BackupScheduler
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.backup.di.BackupLedgerEntryPoint
import com.nextcloud.photos.core.model.BackupState
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A backup run on an emulator (SPEC §7.18.5), with the developer switch of test builds (backup is not on for users yet,
 * `BackupEngine.AVAILABLE`): after the setup, nothing is scheduled until the switch is on; then WorkManager runs the
 * account's backup, which uploads the new Camera photo to the Files app's folder and records it in the ledger.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupRunTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entryPoint = EntryPointAccessors.fromApplication(context, BackupLedgerEntryPoint::class.java)
    private val name = "IMG_e2e_run_${System.currentTimeMillis()}.jpg"
    private val remote = "/InstantUpload/Camera/$name"
    private val photos = mutableListOf<Uri>()

    @Before
    fun setUp() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        MediaPermissions.requested().forEach { automation.grantRuntimePermission(context.packageName, it) }
        grantNotificationPermission()
    }

    @After
    fun tearDown() {
        runBlocking { entryPoint.availability().setDeveloperEngine(false) }
        photos.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        TestServer.deletePath(remote)
    }

    @Test
    fun theDeveloperSwitchRunsTheBackupAndThePhotoIsUploaded() {
        val photo = cameraPhoto(name)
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
            compose.waitUntilAtLeastOneExists(hasText("To /InstantUpload/Camera", substring = true), TIMEOUT)
            compose.onNode(hasText("Save")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Done"), TIMEOUT)
            compose.onNode(hasText("Done")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)

            val account = runBlocking { entryPoint.accounts().currentAccount.first() }!!.id
            val workManager = WorkManager.getInstance(context)
            assertFalse("not on for users yet", BackupEngine.AVAILABLE)
            assertTrue(entryPoint.availability().developerSwitch)
            assertEquals(
                "nothing runs before the switch",
                emptyList<Any>(),
                workManager.getWorkInfosByTag(BackupScheduler.TAG).get(),
            )

            runBlocking { entryPoint.availability().setDeveloperEngine(true) }

            eventually(UPLOAD_TIMEOUT) { TestServer.exists(remote) }
            val id = photo.lastPathSegment!!.toLong()
            eventually(TIMEOUT) {
                runBlocking { entryPoint.ledger().items(account) }
                    .firstOrNull { it.mediaStoreId == id }?.state == BackupState.UPLOADED
            }
            assertTrue(workManager.getWorkInfosForUniqueWork(BackupScheduler.name(account)).get().isNotEmpty())
        }
    }

    /** A photo in DCIM/Camera, as the camera app would write it. */
    private fun cameraPhoto(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        photos += uri
        return uri
    }

    private companion object {
        const val TIMEOUT = 30_000L
        const val UPLOAD_TIMEOUT = 120_000L
        const val SIZE = 64
        const val QUALITY = 90
    }
}
