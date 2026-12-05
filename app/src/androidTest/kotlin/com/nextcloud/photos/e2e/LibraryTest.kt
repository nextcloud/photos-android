/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.GeneralLocation
import androidx.test.espresso.action.GeneralSwipeAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Swipe
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The library end to end (SPEC §7.1–§7.3): the sync shows the server's photos, the viewer opens, favourite reaches the
 * server, Delete with Undo leaves the file on the server, and Info shows the camera details (§7.4).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LibraryTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun signedIn(): ActivityScenario<MainActivity> {
        val server = TestServer.url
        val scenario = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_VIEW, TestServer.loginLink(server))
                .setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        )
        compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
        compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
        compose.skipBackupOffer()
        return scenario
    }

    private val anyPhotoTile get() = first(withContentDescription(startsWith("Photo, ")))

    @Test
    fun syncShowsTheServersPhotos() {
        signedIn().use {
            waitForView(anyPhotoTile)
        }
    }

    @Test
    fun favouriteInTheViewerReachesTheServer() {
        val before = TestServer.photosFolder()
        signedIn().use {
            waitForView(anyPhotoTile).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("Add to favourites"), TIMEOUT)
            compose.onNode(hasContentDescription("Add to favourites")).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Remove from favourites"), TIMEOUT)
            var newFavorite: String? = null
            eventually {
                val now = TestServer.photosFolder()
                newFavorite = now.entries.firstOrNull { it.value && before[it.key] == false }?.key
                newFavorite != null
            }
            newFavorite?.let { TestServer.setFavorite(it, false) }
        }
    }

    @Test
    fun infoShowsTheCameraFromTheServersExif() {
        // Vineyard.jpg of the sample files, the only one from 2018, taken with a Nikon D610.
        val vineyard = first(withContentDescription(allOf(startsWith("Photo, "), containsString("2018"))))
        signedIn().use {
            waitForView(vineyard).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("Info"), TIMEOUT)
            compose.onNode(hasContentDescription("Info")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Nikon D610"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("ISO", substring = true), TIMEOUT)
        }
    }

    @Test
    fun deleteWithUndoKeepsTheFileOnTheServer() {
        val before = TestServer.photosFolder().keys
        signedIn().use {
            waitForView(anyPhotoTile).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("Delete"), TIMEOUT)
            compose.onNode(hasContentDescription("Delete")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Undo"), TIMEOUT)
            compose.onNode(hasText("Undo")).performClick()
            // Longer than the undo window: nothing may have been sent.
            Thread.sleep(UNDO_WINDOW_PLUS_MS)
            assertEquals(before, TestServer.photosFolder().keys)
        }
    }

    @Test
    fun saveToDeviceDownloadsTheOriginalIntoMediaStore() {
        signedIn().use {
            waitForView(anyPhotoTile).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            compose.onNode(hasText("Save to device")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("saved to Pictures/Nextcloud Photos", substring = true), TIMEOUT)
            val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
            val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                arrayOf("%Nextcloud Photos%"),
                null,
            )
                .use { cursor -> assertTrue("Saved photo not in MediaStore", (cursor?.count ?: 0) > 0) }
        }
    }

    /**
     * The viewer opens out of the tile and closes into it (SPEC §6.2): after back and after swipe down the grid is where
     * it was, with the tile shown again.
     */
    @Test
    fun closingTheViewerKeepsTheGridPosition() {
        signedIn().use {
            waitForView(anyPhotoTile)
            val before = tileOnScreen()
            onView(first(withContentDescription(before.description))).perform(click())
            waitForViewer()
            pressBack()
            waitForViewerClosed()
            assertEquals(before, tileOnScreen(before.description))

            onView(first(withContentDescription(before.description))).perform(click())
            waitForViewer()
            onView(isRoot()).perform(
                GeneralSwipeAction(Swipe.SLOW, GeneralLocation.CENTER, GeneralLocation.BOTTOM_CENTER, Press.FINGER),
            )
            waitForViewerClosed()
            assertEquals(before, tileOnScreen(before.description))
        }
    }

    /** A tap on a photo of the Days level opens it in the viewer; closing returns to the days (SPEC §6.4). */
    @Test
    fun aTapOnAPhotoInDaysOpensTheViewer() {
        signedIn().use {
            waitForView(anyPhotoTile)
            compose.onNode(hasText("Days")).performClick()
            val dayPhoto = hasContentDescription("Photo, ", substring = true)
            compose.waitUntilAtLeastOneExists(dayPhoto, TIMEOUT)
            // A real touch, as a finger sends it, not only the click action.
            compose.onAllNodes(dayPhoto)[0].performTouchInput { click() }
            waitForViewer()
            pressBack()
            waitForViewerClosed()
            compose.waitUntilAtLeastOneExists(dayPhoto, TIMEOUT)
            // The zoom level is remembered on the device: back to All Photos for the other tests.
            compose.onNode(hasText("All Photos")).performClick()
            waitForView(anyPhotoTile)
        }
    }

    private data class TileOnScreen(val description: String, val x: Int, val y: Int, val alpha: Float)

    /** The first photo tile (or the one described [description]): where it is and whether it shows. */
    private fun tileOnScreen(description: String? = null): TileOnScreen {
        var tile: TileOnScreen? = null
        val matcher = description?.let { withContentDescription(it) } ?: withContentDescription(startsWith("Photo, "))
        onView(first(matcher)).check { view, _ ->
            val location = IntArray(2).also(view::getLocationOnScreen)
            tile = TileOnScreen(view.contentDescription.toString(), location[0], location[1], view.alpha)
        }
        return requireNotNull(tile)
    }

    private fun waitForViewer() = compose.waitUntilAtLeastOneExists(hasContentDescription("Close"), TIMEOUT)

    private fun waitForViewerClosed() = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasContentDescription("Close")).fetchSemanticsNodes().isEmpty()
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val UNDO_WINDOW_PLUS_MS = 12_000L
    }
}
