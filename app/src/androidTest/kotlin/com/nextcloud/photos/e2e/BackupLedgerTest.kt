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
import android.os.Build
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
import com.nextcloud.photos.core.backup.BackupScanWorker
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.backup.ScanOutcome
import com.nextcloud.photos.core.backup.VolumeScan
import com.nextcloud.photos.core.backup.di.BackupLedgerEntryPoint
import com.nextcloud.photos.core.domain.backup.ScanMode
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backup ledger on an emulator (SPEC §7.18.3): after the backup setup, photos added to DCIM/Camera fill the
 * ledger pass by pass, each pass reading only what changed (MediaStore generations), a deleted photo leaves it, and
 * nothing is uploaded or scheduled: backup is still off (`BackupEngine.AVAILABLE`), so the test runs the passes itself.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupLedgerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entryPoint = EntryPointAccessors.fromApplication(context, BackupLedgerEntryPoint::class.java)
    private val stamp = System.currentTimeMillis()
    private val photos = mutableListOf<Uri>()

    @Before
    fun setUp() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        MediaPermissions.requested().forEach { automation.grantRuntimePermission(context.packageName, it) }
        grantNotificationPermission()
    }

    @After
    fun tearDown() {
        photos.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
    }

    @Test
    fun cameraPhotosFillTheLedgerIncrementallyAndNothingIsUploaded() {
        // The setup lists the folders that hold photos: Camera needs one.
        val first = cameraPhoto("IMG_e2e_ledger_1_$stamp.jpg")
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
        }
        val account = runBlocking { entryPoint.accounts().currentAccount.first() }!!.id

        scan(account)
        val firstRow = row(account, first)
        assertNotNull("in the ledger after the first pass", firstRow)
        assertEquals(BackupState.PENDING, firstRow!!.state)
        assertEquals("/InstantUpload/Camera/IMG_e2e_ledger_1_$stamp.jpg", firstRow.remotePath)

        val second = cameraPhoto("IMG_e2e_ledger_2_$stamp.jpg")
        val pass = scan(account)
        assertNotNull(row(account, second))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(ScanMode.INCREMENTAL, pass.mode)
            // Only the new photo (and what else the system changed meanwhile), not the whole folder.
            assertTrue("read ${pass.read}", pass.read in 1..MAX_READ)
        }

        context.contentResolver.delete(first, null, null)
        scan(account)
        assertNull("a deleted photo that waited leaves the ledger", row(account, first))
        assertNotNull(row(account, second))

        assertEquals(
            "backup is off: no pass is scheduled",
            emptyList<Any>(),
            WorkManager.getInstance(context).getWorkInfosByTag(BackupScanWorker.TAG).get(),
        )
        assertFalse(TestServer.exists("/InstantUpload/Camera/IMG_e2e_ledger_1_$stamp.jpg"))
        assertFalse(TestServer.exists("/InstantUpload/Camera/IMG_e2e_ledger_2_$stamp.jpg"))
    }

    private fun scan(account: AccountId): VolumeScan = runBlocking {
        val outcome = entryPoint.scanner().scan(account)
        assertTrue("$outcome", outcome is ScanOutcome.Done)
        (outcome as ScanOutcome.Done).volumes.getValue(PRIMARY)
    }

    private fun row(account: AccountId, uri: Uri): BackupLedgerItem? = runBlocking {
        val id = uri.lastPathSegment!!.toLong()
        entryPoint.ledger().items(account).firstOrNull { it.mediaStoreId == id }
    }

    /** A photo in DCIM/Camera, as the camera app would write it. */
    private fun cameraPhoto(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        photos += uri
        return uri
    }

    private companion object {
        const val TIMEOUT = 30_000L
        const val SIZE = 64
        const val QUALITY = 90
        const val PRIMARY = "external_primary"

        /** Other apps (the media scanner) may touch a few files meanwhile. */
        const val MAX_READ = 5
    }
}
