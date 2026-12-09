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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.startsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Empty states end to end (SPEC §6.3): Search without results offers "Clear", which brings back the recent searches;
 * clearing those brings back the intro.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StatesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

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
    fun searchWithoutResultsShowsTheEmptyStateAndClearsIt() {
        signedIn().use {
            // The library has synced, so the search runs over the server's photos.
            waitForView(first(withContentDescription(startsWith("Photo, "))))
            compose.onNode(hasText("Search") and isSelectable()).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Search your photos"), TIMEOUT)
            compose.onNode(hasSetTextAction()).performTextInput(NO_MATCH)
            // The words are suggested as a chip (SR-1); choosing it searches (SR-2).
            compose.waitUntilAtLeastOneExists(hasText("Search for “$NO_MATCH”"), TIMEOUT)
            compose.onNode(hasText("Search for “$NO_MATCH”")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("No photos found"), TIMEOUT)
            compose.onNode(hasText("Clear all")).performClick()
            // The search is remembered; clearing the recent searches brings back the intro.
            compose.waitUntilAtLeastOneExists(hasText("Recent searches"), TIMEOUT)
            compose.onNode(hasText(NO_MATCH) and hasClickAction()).assertExists()
            compose.onNode(hasContentDescription("Clear recent searches")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("dates like", substring = true), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val NO_MATCH = "zzqxjv"
    }
}
