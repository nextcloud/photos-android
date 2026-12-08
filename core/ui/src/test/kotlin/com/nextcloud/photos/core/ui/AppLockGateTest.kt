/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.model.AppLockStatus
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App lock's gate (SPEC §7.25) with a fake authenticator: nothing of the app shows while locked, links and other entry
 * points wait for the unlock, and the app's state comes back after it.
 */
@RunWith(AndroidJUnit4::class)
class AppLockGateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var now = 0L
    private val authenticator = FakeAuthenticator()

    @After
    fun tearDown() = scope.cancel()

    private fun appLock(settings: AppSettings): AppLock =
        AppLock(FakeSettingsRepository(settings)) { now }.also { it.follow(scope) }

    private fun setContent(appLock: AppLock, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDeviceAuthenticator provides authenticator) {
            AppLockGate(appLock, content = content)
        }
    }

    @Test
    fun withoutAppLockTheContentShowsAtOnce() {
        setContent(appLock(AppSettings(appLock = false))) { Text("Library") }
        compose.onNodeWithText("Library").assertIsDisplayed()
        assertEquals(0, authenticator.prompts)
    }

    @Test
    fun aLinkWaitsForTheUnlock() {
        authenticator.answer = false
        val lock = appLock(AppSettings(appLock = true))
        var opened: String? = null
        // As MainActivity: the link stays pending until the app's content handles it.
        setContent(lock) { LaunchedEffect(Unit) { opened = "nc://login" } }

        compose.onNodeWithTag(APP_LOCK_TAG).assertIsDisplayed()
        assertEquals(1, authenticator.prompts)
        assertEquals(null, opened)
        assertEquals(AppLockStatus.LOCKED, lock.status.value)

        // Dismissed: "Unlock" asks again.
        authenticator.answer = true
        compose.onNodeWithText("Unlock").performClick()
        compose.waitForIdle()
        assertEquals(2, authenticator.prompts)
        assertEquals("nc://login", opened)
        assertEquals(AppLockStatus.UNLOCKED, lock.status.value)
    }

    @Test
    fun theStateComesBackAfterTheUnlock() {
        val lock = appLock(AppSettings(appLock = true, appLockTimeout = AppLockTimeout.IMMEDIATELY))
        setContent(lock) {
            var count by rememberSaveable { mutableIntStateOf(0) }
            Column {
                Text("Opened $count")
                Button(onClick = { count++ }) { Text("More") }
            }
        }
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Opened 1").assertIsDisplayed()

        authenticator.answer = false
        lock.onBackground()
        compose.waitForIdle()
        compose.onNodeWithTag(APP_LOCK_TAG).assertIsDisplayed()
        compose.onNodeWithText("Opened 1").assertDoesNotExist()

        authenticator.answer = true
        compose.onNodeWithText("Unlock").performClick()
        compose.onNodeWithText("Opened 1").assertIsDisplayed()
    }

    @Test
    fun withoutAScreenLockTheAppStaysLocked() {
        authenticator.available = false
        setContent(appLock(AppSettings(appLock = true))) { Text("Library") }
        compose.onNodeWithText("Set screen lock").assertIsDisplayed()
        compose.onNodeWithText("Library").assertDoesNotExist()
        assertEquals(0, authenticator.prompts)
    }

    @Test
    fun thePromptDoesNotCountAsLeavingTheApp() {
        val lock = appLock(AppSettings(appLock = true))
        authenticator.onPrompt = {
            // The device's PIN screen covers the app.
            lock.onBackground()
            lock.onForeground()
        }
        setContent(lock) { Text("Library") }
        compose.onNodeWithText("Library").assertIsDisplayed()
        assertTrue(authenticator.prompts == 1)
    }

    /** Answers each prompt at once with [answer]. */
    private class FakeAuthenticator : DeviceAuthenticator {
        var available = true
        var answer = true
        var prompts = 0
        var onPrompt: () -> Unit = {}

        override fun isAvailable(context: Context) = available

        @Composable
        override fun rememberPrompt(title: String, onResult: (Boolean) -> Unit): () -> Unit = remember(onResult) {
            {
                prompts++
                onPrompt()
                onResult(answer)
            }
        }
    }
}
