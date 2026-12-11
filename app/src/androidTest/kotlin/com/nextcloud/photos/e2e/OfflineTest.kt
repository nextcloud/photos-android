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
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.images.LOCAL_IMAGE_TAG
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.endsWith
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

/**
 * Available offline end to end (SPEC §7.19): a photo made available offline from the viewer is downloaded by the
 * background job, gets the badge in the grid, and opens in the viewer from the device with the network switched off.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OfflineTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @After
    fun networkBackOn() {
        shell("svc wifi enable")
        shell("svc data enable")
        // The next test class must not start while the emulator is still reconnecting: it would fail with "Network is
        // unreachable" or "Failed to connect to 10.0.2.2" in its setup.
        eventually(timeoutMillis = NETWORK_BACK_MS) { serverAnswers() }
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
    fun aPhotoMadeAvailableOfflineOpensWithoutNetwork() {
        signedIn().use {
            // The emulator's network may count as metered: allow downloads on any network.
            compose.waitUntilAtLeastOneExists(hasContentDescription("Settings"), TIMEOUT)
            compose.onNode(hasContentDescription("Settings")).performClick()
            // The lists are lazy: entries below the screen exist only once scrolled to.
            compose.waitUntilAtLeastOneExists(hasScrollToNodeAction(), TIMEOUT)
            compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Storage"))
            compose.onNode(hasText("Storage")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Previews"), TIMEOUT)
            compose.onAllNodes(hasScrollToNodeAction()).onLast()
                .performScrollToNode(hasText("Download only on Wi-Fi"))
            compose.onNode(hasText("Download only on Wi-Fi")).performClick()
            pressBack()
            pressBack()

            waitForView(first(withContentDescription(startsWith("Photo, ")))).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            // The menu scrolls once it is longer than the screen.
            compose.onNode(hasText("Make available offline")).performScrollTo().performClick()
            compose.waitUntilAtLeastOneExists(hasText("will be available offline", substring = true), TIMEOUT)
            pressBack()

            // Downloaded by the WorkManager job: the tile gets the badge.
            val offlineTile = first(withContentDescription(allOf(startsWith("Photo, "), endsWith("available offline"))))
            waitForView(offlineTile, DOWNLOAD_TIMEOUT)

            shell("svc wifi disable")
            shell("svc data disable")
            waitForView(offlineTile).perform(click())
            compose.waitUntilAtLeastOneExists(hasText("You're offline", substring = true), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasTestTag(LOCAL_IMAGE_TAG), TIMEOUT)
        }
    }

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private fun serverAnswers(): Boolean = runCatching {
        val connection = URL("${TestServer.url}/status.php").openConnection() as HttpURLConnection
        connection.connectTimeout = PROBE_TIMEOUT_MS
        connection.readTimeout = PROBE_TIMEOUT_MS
        try {
            connection.responseCode == HttpURLConnection.HTTP_OK
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)

    private companion object {
        const val TIMEOUT = 60_000L
        const val DOWNLOAD_TIMEOUT = 120_000L
        const val NETWORK_BACK_MS = 90_000L
        const val PROBE_TIMEOUT_MS = 3_000
    }
}
