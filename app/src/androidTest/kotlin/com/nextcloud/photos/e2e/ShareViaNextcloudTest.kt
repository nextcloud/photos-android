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
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.startsWith
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Share via Nextcloud" end to end (SH-7): the viewer's menu opens the android-common share screen for the photo,
 * which shares it with bob (from scripts/test-server.sh).
 *
 * Pending until it runs on Nextcloud 36: skipped unless the test server has the Sharing app's API (CI's Nextcloud 33
 * has only files_sharing, where the app does not offer "Share via Nextcloud").
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareViaNextcloudTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Before
    fun needsTheSharingApi() = TestServer.assumeSharingApi()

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
    fun sharePhotoWithAUser() {
        signedIn().use {
            waitForView(first(withContentDescription(startsWith("Photo, ")))).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            compose.onNode(hasText("Share via Nextcloud")).performClick()

            // The android-common share screen: add a share, find bob, send.
            compose.waitUntilAtLeastOneExists(hasContentDescription("Add"), TIMEOUT)
            compose.onNode(hasContentDescription("Add")).performClick()
            compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
            compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("bob")
            compose.waitUntilAtLeastOneExists(hasText("Bob Example"), TIMEOUT)
            compose.onAllNodes(hasText("Bob Example")).onFirst().performClick()
            compose.waitUntilAtLeastOneExists(hasText("Send"), TIMEOUT)
            compose.onNode(hasText("Send")).performClick()

            // The share is listed with bob.
            compose.waitUntilAtLeastOneExists(hasText("Bob Example"), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
