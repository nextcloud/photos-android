/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.backup.di.BackupLedgerEntryPoint
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.feature.backup.FREE_UP_BUTTON_TAG
import com.nextcloud.photos.feature.backup.FREE_UP_DONE_TAG
import com.nextcloud.photos.feature.backup.FREE_UP_ROW_TAG
import com.nextcloud.photos.home.BACKUP_SUMMARY_TAG
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * "Free up space on this phone" on an emulator (SPEC §7.18.8), with the developer switch of test builds: a Camera photo
 * is backed up, the free-up screen offers it (only it is chosen in the review), Android's own trash request is allowed,
 * and the photo is in the phone's trash while it stays on the server.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FreeUpTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entryPoint = EntryPointAccessors.fromApplication(context, BackupLedgerEntryPoint::class.java)
    private val name = "IMG_e2e_free_up_${System.currentTimeMillis()}.jpg"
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
        runBlocking {
            entryPoint.availability().setDeveloperEngine(false)
            entryPoint.store().setFreeUpOptions(FreeUpOptions())
        }
        photos.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        TestServer.deletePath(remote)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R) // the system's trash
    fun aBackedUpPhotoGoesToThePhonesTrashAndStaysOnTheServer() {
        val photo = cameraPhoto(name)
        val id = photo.lastPathSegment!!.toLong()
        ActivityScenario.launch<MainActivity>(
            Intent(
                Intent.ACTION_VIEW,
                TestServer.loginLink(TestServer.url),
            ).setClass(context, MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
            compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
            compose.skipBackupOffer()

            // Backup of Camera, run by the engine of test builds; the photo is new, so nothing recent is kept.
            val account = runBlocking { entryPoint.accounts().currentAccount.first() }!!.id
            runBlocking {
                entryPoint.store().update(account) { it.copy(wanted = true, setUp = true) }
                entryPoint.store().setFreeUpOptions(FreeUpOptions(FreeUpKeepPeriod.NONE, keepFavorites = false))
                entryPoint.availability().setDeveloperEngine(true)
            }
            eventually(UPLOAD_TIMEOUT) { TestServer.exists(remote) }
            eventually(TIMEOUT) {
                runBlocking { entryPoint.ledger().items(account) }
                    .firstOrNull { it.mediaStoreId == id }?.state == BackupState.UPLOADED
            }

            // Account menu › backup screen › "Free up space on this phone".
            compose.onNode(hasContentDescription("Accounts")).performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag(BACKUP_SUMMARY_TAG), TIMEOUT)
            compose.onNode(hasTestTag(BACKUP_SUMMARY_TAG)).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Not backed up yet"), TIMEOUT)
            // The row is further down the list (not composed until scrolled to), once the estimate is there.
            eventually(TIMEOUT) {
                val lists = compose.onAllNodes(hasScrollToNodeAction())
                lists.fetchSemanticsNodes().indices.any { index ->
                    runCatching { lists[index].performScrollToNode(hasTestTag(FREE_UP_ROW_TAG)) }.isSuccess
                }
            }
            compose.onNode(hasTestTag(FREE_UP_ROW_TAG)).performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag(FREE_UP_BUTTON_TAG), TIMEOUT)

            // Only this photo: other Camera photos of the emulator stay.
            compose.onNode(hasText("Review photos")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Deselect all"), TIMEOUT)
            compose.onNode(hasText("Deselect all")).performClick()
            compose.onNode(hasContentDescription(name)).performClick()
            compose.onNode(hasContentDescription("Back")).performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag(FREE_UP_BUTTON_TAG), TIMEOUT)
            compose.onNode(hasTestTag(FREE_UP_BUTTON_TAG)).performClick()
            compose.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()

            // Android's own question (MediaStore.createTrashRequest). For a file the app itself wrote (as here) the
            // system may not ask, so the question is answered when it shows.
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            eventually(SYSTEM_TIMEOUT) {
                (device.findObject(By.res("android:id/button1")) ?: device.findObject(By.text(ALLOW)))?.click()
                done()
            }
            compose.waitUntilAtLeastOneExists(hasTestTag(FREE_UP_DONE_TAG), TIMEOUT)
            compose.onNode(hasText("1 photo or video", substring = true)).assertExists()
            assertTrue("in the phone's trash", trashed(id))
            assertTrue("nothing is deleted on the server", TestServer.exists(remote))
            val row = runBlocking { entryPoint.ledger().items(account) }.first { it.mediaStoreId == id }
            assertTrue(row.state == BackupState.UPLOADED && !row.present)
        }
    }

    /** The result shows; false while the system's question covers the app (no Compose hierarchy then). */
    private fun done() =
        runCatching { compose.onAllNodes(hasTestTag(FREE_UP_DONE_TAG)).fetchSemanticsNodes().isNotEmpty() }
            .getOrDefault(false)

    /** Whether MediaStore has the photo [id] in its trash (a query for one item's URI shows trashed items too). */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun trashed(id: Long): Boolean {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns._ID} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(id.toString()))
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }
        return context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns.IS_TRASHED),
            args,
            null,
        )?.use { it.moveToFirst() && it.getInt(0) == 1 } == true
    }

    /** A photo in DCIM/Camera, as the camera app would write it. */
    private fun cameraPhoto(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        photos += uri
        return uri
    }

    private companion object {
        const val TIMEOUT = 30_000L
        const val UPLOAD_TIMEOUT = 120_000L
        const val SYSTEM_TIMEOUT = 60_000L
        val ALLOW: Pattern = Pattern.compile("(?i)allow|move to trash")
        const val SIZE = 64
        const val QUALITY = 90
    }
}
