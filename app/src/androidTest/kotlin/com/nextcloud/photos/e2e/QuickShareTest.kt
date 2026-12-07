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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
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
 * Quick share end to end (SH-4): a photo selected in the library is shared as a link; the server gets a new album
 * "Shared on <date>" with the photo and a public link, whose address shows in the sheet. The album is deleted after.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class QuickShareTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var before: Set<String> = emptySet()

    /** The albums this test made (the name has today's date and maybe a suffix, so it is found by difference). */
    private fun made() = TestServer.albumNames() - before

    @Before
    fun setUp() {
        // OfflineTest runs right before and turns the emulator's network off; it takes a moment to come back.
        eventually { runCatching { before = TestServer.albumNames() }.isSuccess }
    }

    @After
    fun tearDown() = made().filter { it.startsWith("Shared on ") }.forEach(TestServer::deleteAlbum)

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
    fun aSelectedPhotoIsSharedAsALink() {
        signedIn().use {
            waitForView(first(withContentDescription(startsWith("Photo, ")))).perform(longClick())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More options"), TIMEOUT)
            compose.onNode(hasContentDescription("More options")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Share as link"), TIMEOUT)
            compose.onNode(hasText("Share as link")).performClick()

            compose.waitUntilAtLeastOneExists(hasText("Create link"), TIMEOUT)
            compose.onNode(hasText("Create link")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("/index.php/apps/photos/public/", substring = true), TIMEOUT)

            // The server has the album with the photo and its link.
            eventually { made().any { it.startsWith("Shared on ") } }
            val album = made().single { it.startsWith("Shared on ") }
            eventually { TestServer.albumItemCount(album) == 1 }
            eventually { TestServer.albumCollaborators(album).contains("<type>3</type>") }

            compose.onNode(hasTestTag(QUICK_SHARE)).performScrollToNode(hasText("Done"))
            compose.onNode(hasText("Done")).performClick()
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val QUICK_SHARE = "quickShare"
    }
}
