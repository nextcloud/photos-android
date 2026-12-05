/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.startsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A hardware keyboard in the Library and the viewer (SPEC §6.6), against the test server. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class KeyboardTest {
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

    private fun press(keyCode: Int, meta: Int = 0) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val time = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        instrumentation.sendKeySync(KeyEvent(time, time, KeyEvent.ACTION_UP, keyCode, 0, meta))
        compose.waitForIdle()
    }

    @Test
    fun selectAllEscapeAndOpenWithTheKeyboard() {
        signedIn().use {
            waitForView(first(withContentDescription(startsWith("Photo, "))))

            press(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
            compose.waitUntilAtLeastOneExists(hasText("selected", substring = true), TIMEOUT)
            press(KeyEvent.KEYCODE_ESCAPE)
            compose.waitUntilDoesNotExist(hasContentDescription("Cancel selection"), TIMEOUT)

            // The first arrow may only take the window out of touch mode; the next ones move the cursor.
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            press(KeyEvent.KEYCODE_ENTER)
            compose.waitUntilAtLeastOneExists(hasContentDescription("Info"), TIMEOUT)
            press(KeyEvent.KEYCODE_ESCAPE)
            compose.waitUntilDoesNotExist(hasContentDescription("Info"), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
