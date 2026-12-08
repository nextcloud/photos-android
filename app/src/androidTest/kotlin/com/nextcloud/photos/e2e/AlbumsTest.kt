/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Albums end to end (AL-1…AL-5): a new album with a photo from a selection reaches the server, it shows in Collections,
 * opens as a grid, a photo is removed from it, and the album is deleted, on the server too.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AlbumsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val album = "$PREFIX${System.currentTimeMillis()}"

    /** Albums left by earlier runs that did not get to clean up would push the cards further down. */
    @Before
    fun setUp() = TestServer.albumNames().filter { it.startsWith(PREFIX) }.forEach(TestServer::deleteAlbum)

    @After
    fun tearDown() = TestServer.deleteAlbum(album)

    private fun signedIn(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_VIEW, TestServer.loginLink(TestServer.url))
                .setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        )
        compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
        compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
        compose.skipBackupOffer()
        return scenario
    }

    private val anyPhotoTile get() = first(withContentDescription(startsWith("Photo, ")))

    @Test
    fun createAddOpenRemoveDelete() {
        signedIn().use {
            // Select a photo and put it into a new album.
            waitForView(anyPhotoTile).perform(longClick())
            compose.waitUntilAtLeastOneExists(hasContentDescription("Add to album"), TIMEOUT)
            compose.onNode(hasContentDescription("Add to album")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("New album"), TIMEOUT)
            compose.onNode(hasText("New album")).performClick()
            compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasAnyAncestor(isDialog()), TIMEOUT)
            compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(album)
            compose.onNode(hasText("Create") and hasAnyAncestor(isDialog())).performClick()
            eventually { TestServer.albumItemCount(album) == 1 }

            // It is in Collections and opens as a grid.
            compose.onNode(hasText("Collections")).performClick()
            compose.scrollToItem(hasText(album))
            compose.onNode(hasText(album)).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Album options"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("1 item", substring = true), TIMEOUT)

            // Remove the photo from the album: it stays in the library.
            waitForView(anyPhotoTile).perform(longClick())
            compose.waitUntilAtLeastOneExists(hasContentDescription("Remove from album"), TIMEOUT)
            compose.onNode(hasContentDescription("Remove from album")).performClick()
            eventually { TestServer.albumItemCount(album) == 0 }

            // Delete the album.
            compose.onNode(hasContentDescription("Album options")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Delete album"), TIMEOUT)
            compose.onNode(hasText("Delete album")).performClick()
            compose.onNode(hasText("Delete album") and hasAnyAncestor(isDialog())).performClick()
            eventually { TestServer.albumItemCount(album) == null }
        }
    }

    /** AL-4: a new, empty album gets a photo from the picker inside it. */
    @Test
    fun addPhotosFromTheLibraryPicker() {
        signedIn().use {
            compose.waitUntilAtLeastOneExists(hasText("Collections"), TIMEOUT)
            compose.onNode(hasText("Collections")).performClick()
            // The albums' header is below the collections rows on the small emulator.
            compose.scrollToItem(hasText("New album"))
            compose.onNode(hasText("New album")).performClick()
            compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasAnyAncestor(isDialog()), TIMEOUT)
            compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))[0].performTextInput(album)
            compose.onNode(hasText("Create") and hasAnyAncestor(isDialog())).performClick()
            eventually { TestServer.albumItemCount(album) == 0 }

            // The new album opens empty and offers "Add photos" from the library. (A refresh of the album list that
            // the server answered before the create used to delete the album here, the screen then stayed blank.)
            compose.waitUntilAtLeastOneExists(hasContentDescription("Album options"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("Add photos"), TIMEOUT)
            compose.onNode(hasText("Add photos")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Select photos to add"), TIMEOUT)
            // The picker is always selecting: a tap picks the photo.
            waitForView(anyPhotoTile).perform(click())
            compose.waitUntilAtLeastOneExists(hasText("Add 1"), TIMEOUT)
            compose.onNode(hasText("Add 1")).performClick()

            eventually { TestServer.albumItemCount(album) == 1 }
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val PREFIX = "E2E album "
    }
}
