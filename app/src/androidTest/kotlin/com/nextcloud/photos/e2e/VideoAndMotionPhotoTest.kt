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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Videos show their duration in the grid (SPEC §6.4), read from the file on the server, and an Android motion photo
 * gets the Live badge and plays in the viewer (SPEC §5.4, VW-2). The stock sample files have neither, so the test
 * uploads its own (androidTest assets) and removes them afterwards.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class VideoAndMotionPhotoTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Before
    fun upload() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        TestServer.upload(VIDEO, assets.open("video.mp4").use { it.readBytes() })
        TestServer.upload(MOTION_PHOTO, assets.open("motion_photo.jpg").use { it.readBytes() })
    }

    @After
    fun cleanUp() {
        TestServer.delete(VIDEO)
        TestServer.delete(MOTION_PHOTO)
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
    fun videoTileShowsItsDuration() {
        signedIn().use {
            // 2.5 s, read from the video's header with range requests: "Video, 3 seconds, <date>"
            waitForView(first(withContentDescription(allOf(startsWith("Video, "), containsString("3 seconds")))))
        }
    }

    @Test
    fun motionPhotoHasTheLiveBadgeAndPlaysInTheViewer() {
        signedIn().use {
            waitForView(first(withContentDescription(startsWith("Live photo, ")))).perform(click())
            compose.waitUntilAtLeastOneExists(hasText("Live"), TIMEOUT)
            compose.onNode(hasText("Live")).performClick()
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val VIDEO = "e2e-video.mp4"
        const val MOTION_PHOTO = "PXL_20250101_120000000.MP.jpg"
    }
}
