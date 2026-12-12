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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.containsString
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Partner sharing end to end (SH-8): bob shares a folder with the user, who turns it on in Settings › Partner sharing;
 * its photo then shows in the Library, marked as shared by bob.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PartnerSharingTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val folder = "Partner e2e ${System.nanoTime()}"

    @After
    fun tearDown() = TestServer.deleteBobsFolder(folder)

    @Test
    fun aFolderSharedByBobJoinsTheLibrary() {
        TestServer.shareFolderFromBob(folder)
        ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_VIEW, TestServer.loginLink(TestServer.url))
                .setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
            compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
            compose.skipBackupOffer()
            compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)

            compose.onNode(hasContentDescription("Settings")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Timeline folders"), TIMEOUT)
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Partner sharing"))
            compose.onNode(hasText("Partner sharing")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("/$folder"), TIMEOUT)
            compose.onNode(hasText("/$folder")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Show partner photos in the library"), TIMEOUT)

            pressBack()
            pressBack()
            waitForView(first(withContentDescription(containsString("shared by Bob Example"))))
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
