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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.PhotosApplication
import com.nextcloud.photos.core.ui.APP_LOCK_TAG
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App lock end to end (SPEC §7.25): with a PIN on the emulator, Settings turns app lock on after the PIN, and the app
 * asks for it again when it comes back from the background.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application: PhotosApplication = ApplicationProvider.getApplicationContext()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun setUp() = shell("locksettings set-pin $PIN")

    @After
    fun tearDown() {
        // Off again for the other tests, and the emulator without a PIN.
        runBlocking { application.settings.setAppLock(false) }
        shell("locksettings clear --old $PIN")
    }

    @Test
    fun theAppAsksForThePinWhenItComesBack() {
        ActivityScenario.launch<MainActivity>(
            Intent(
                Intent.ACTION_VIEW,
                TestServer.loginLink(TestServer.url),
            ).setClass(application, MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
            compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
            compose.skipBackupOffer()
            compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)

            compose.onNode(hasContentDescription("Settings")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Timeline folders"), TIMEOUT)
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("App lock"))
            compose.onNode(hasText("App lock")).performClick()
            enterPin()
            // On: when it locks and "Hide in recent apps" show.
            eventually(TIMEOUT) {
                runCatching { compose.onNode(hasScrollAction()).performScrollToNode(hasText("Hide in recent apps")) }
                    .isSuccess
            }
            compose.waitUntilAtLeastOneExists(hasText("Immediately"), TIMEOUT)

            // To the home screen and back: locked, until the PIN.
            device.pressHome()
            device.waitForIdle()
            application.startActivity(
                Intent(application, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            compose.waitUntilAtLeastOneExists(hasTestTag(APP_LOCK_TAG), TIMEOUT)
            enterPin()
            compose.waitUntilAtLeastOneExists(hasText("Hide in recent apps"), TIMEOUT)
            compose.onNode(hasTestTag(APP_LOCK_TAG)).assertDoesNotExist()
        }
    }

    /** Types the PIN into the system's prompt (BiometricPrompt with the device credential; no biometrics enrolled). */
    private fun enterPin() {
        device.wait(Until.hasObject(By.res(SYSTEM_UI, "lockPassword")), PROMPT_TIMEOUT)
        shell("input text $PIN")
        shell("input keyevent $KEYCODE_ENTER")
    }

    private fun shell(command: String) =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()

    private companion object {
        const val PIN = "1234"
        const val SYSTEM_UI = "com.android.systemui"
        const val KEYCODE_ENTER = 66
        const val TIMEOUT = 60_000L
        const val PROMPT_TIMEOUT = 15_000L
    }
}
