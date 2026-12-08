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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.backup.di.BackupLedgerEntryPoint
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.home.BACKUP_SUMMARY_TAG
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.hamcrest.Matchers.endsWith
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The backup screen and the device photos of the Library on an emulator (SPEC §7.18.6, §7.18.7), with the developer
 * switch of test builds (backup is not on for users yet): a new Camera photo of a paused backup stands in the Library
 * with its badge, the account menu counts it and opens the backup screen, and Resume there uploads it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entryPoint = EntryPointAccessors.fromApplication(context, BackupLedgerEntryPoint::class.java)
    private val name = "IMG_e2e_screen_${System.currentTimeMillis()}.jpg"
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
    fun aPhotoThatIsNotBackedUpShowsInTheLibraryAndTheBackupScreenBacksItUp() {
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

            // Paused, so that nothing uploads before the screen asks for it; then the engine of test builds.
            val account = runBlocking { entryPoint.accounts().currentAccount.first() }!!.id
            runBlocking {
                entryPoint.store().update(account) { it.copy(paused = true) }
                entryPoint.availability().setDeveloperEngine(true)
                entryPoint.scanner().scan(account)
            }
            val id = photo.lastPathSegment!!.toLong()
            eventually(TIMEOUT) {
                runBlocking { entryPoint.ledger().items(account) }.any { it.mediaStoreId == id }
            }

            // The Library shows it with its badge (the grid is a RecyclerView: its tiles are Views).
            waitForView(first(withContentDescription(endsWith(", not backed up"))), TIMEOUT)

            // The account menu counts it and opens the backup screen.
            compose.onNode(hasContentDescription("Accounts")).performClick()
            compose.waitUntilAtLeastOneExists(hasTestTag(BACKUP_SUMMARY_TAG), TIMEOUT)
            assertTrue(
                compose.onAllNodes(hasText("not backed up", substring = true)).fetchSemanticsNodes().isNotEmpty(),
            )
            compose.onNode(hasTestTag(BACKUP_SUMMARY_TAG)).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Not backed up yet"), TIMEOUT)
            compose.onNode(hasText("Paused")).assertExists()

            compose.onNode(hasText("Resume")).performClick()
            eventually(UPLOAD_TIMEOUT) { TestServer.exists(remote) }
            eventually(TIMEOUT) {
                runBlocking { entryPoint.ledger().items(account) }
                    .firstOrNull { it.mediaStoreId == id }?.state == BackupState.UPLOADED
            }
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
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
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
