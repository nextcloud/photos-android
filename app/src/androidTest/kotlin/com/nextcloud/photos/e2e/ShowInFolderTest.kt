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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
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
 * "Show in folder" (FS-3) end to end: from the viewer, Collections opens the photo's folder (/Photos) with the photo
 * on screen, and Back goes up to the Folders view.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShowInFolderTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val name = "InFolder-${System.nanoTime()}.jpg"

    @After
    fun cleanUp() {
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
    fun theViewerOpensThePhotosFolderWithThePhoto() {
        // In 2033, so that its tile is the only one of that year.
        TestServer.upload(name, Base64.decode(TINY_JPEG, Base64.DEFAULT), mtime = MTIME_2033)
        val tile = allOf(withContentDescription(startsWith("Photo, ")), withContentDescription(containsString("2033")))
        signedIn().use {
            waitForView(first(tile)).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            compose.onNode(hasText("Show in folder")).performClick()

            // The folder's grid, scrolled to the photo, under the breadcrumb Folders › Photos.
            compose.waitUntilAtLeastOneExists(hasText("Folders"), TIMEOUT)
            waitForView(first(tile))
            pressBack()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Photos, folder", substring = true), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L

        /** 3 March 2033, 12:00 UTC. */
        const val MTIME_2033 = 1_993_464_000L

        /** A 16 × 16 JPEG. */
        const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
