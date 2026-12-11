/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.util.Base64
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Archive (SPEC §7.13) end to end: a photo archived in the viewer moves to `/.archive/<path>` on the server (the web
 * app's convention) and leaves the library; Collections › Archive and Recently deleted (§7.14) are behind the
 * device's lock, which the test emulator does not have, so they ask for one.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ArchiveAndTrashTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val name = "Archive-${System.nanoTime()}.jpg"

    @After
    fun cleanUp() {
        TestServer.deletePath("/.archive/Photos/$name")
        TestServer.delete(name)
    }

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

    @Test
    fun anArchivedPhotoMovesToTheArchiveFolderAndLeavesTheLibrary() {
        // In 2031, so that its tile is the only one of that year.
        TestServer.upload(name, Base64.decode(TINY_JPEG, Base64.DEFAULT), mtime = MTIME_2031)
        val tile = allOf(withContentDescription(startsWith("Photo, ")), withContentDescription(containsString("2031")))
        signedIn().use {
            waitForView(first(tile)).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            // The menu scrolls once it is longer than the screen.
            compose.onNode(hasText("Archive")).performScrollTo().performClick()
            compose.waitUntilAtLeastOneExists(hasText("Archived"), TIMEOUT)

            eventually { TestServer.exists("/.archive/Photos/$name") && !TestServer.exists("/Photos/$name") }
            pressBack()
            eventually { runCatching { onView(first(tile)).check(doesNotExist()) }.isSuccess }

            // The archive and the trash bin ask for the device's lock; the emulator has none.
            compose.onNode(hasText("Collections")).performClick()
            openUtility("Archive")
            compose.waitUntilAtLeastOneExists(hasText("Archive is locked"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("Set screen lock"), TIMEOUT)
            pressBack()
            openUtility("Recently deleted")
            compose.waitUntilAtLeastOneExists(hasText("Recently deleted is locked"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("Set screen lock"), TIMEOUT)
        }
    }

    /** The utilities are at the end of the lazy Collections list. */
    private fun openUtility(label: String) {
        compose.waitUntilAtLeastOneExists(hasScrollToNodeAction(), TIMEOUT)
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(label))
        compose.onNode(hasText(label)).performClick()
    }

    private companion object {
        const val TIMEOUT = 60_000L

        /** 1 March 2031, 12:00 UTC. */
        const val MTIME_2031 = 1_930_219_200L

        /** A 16 × 16 JPEG. */
        const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
