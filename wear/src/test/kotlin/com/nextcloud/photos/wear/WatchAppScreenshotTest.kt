/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.wear.ui.WatchApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/** The watch app (SPEC §10): photo of the day, On this day, favourites, the pager, and what it says instead. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w227dp-h227dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class WatchAppScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(digest: WatchDigest?) {
        compose.setContent {
            WatchApp(digest, TestPhotos.today, TestPhotos::bitmap, ZoneOffset.UTC) {
                // A fixed time, so the screenshots do not change with the clock.
                TimeText(timeSource = FixedTime)
            }
        }
    }

    private object FixedTime : TimeSource {
        @Composable
        override fun currentTime(): String = "10:09"
    }

    @Test
    fun photoOfTheDay() {
        show(TestPhotos.digest)
        compose.onNodeWithText("3 years ago").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The watch's largest font size (SPEC §6.5). */
    @Test
    @Config(fontScale = 2.0f)
    fun photoOfTheDayLargeFont() {
        show(TestPhotos.digest)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun onThisDay() {
        show(TestPhotos.digest)
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithText("On this day").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun aPhotoOpensFullScreen() {
        show(TestPhotos.digest)
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Photo, Dec 10, 2021").performClick()
        compose.onNodeWithText("2 of 3").assertExists()
        compose.onNodeWithText("5 years ago").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun favorites() {
        show(TestPhotos.digest)
        repeat(2) {
            compose.onRoot().performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Favourites").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun lockedShowsNoPhoto() {
        show(WatchDigest(TestPhotos.today.toEpochDay(), locked = true))
        compose.onNodeWithText("App lock is on. Your photos are not shown on the watch.").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun beforeTheFirstDigestItAsksForThePhone() {
        show(null)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
