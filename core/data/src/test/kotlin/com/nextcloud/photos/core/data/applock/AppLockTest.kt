/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.applock

import android.app.Activity
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AppLockStatus
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    private var now = 0L

    @Test
    fun locksAtStartAndFollowsTheSettings() = runTest(UnconfinedTestDispatcher()) {
        val settings = FakeSettingsRepository(AppSettings(appLock = true))
        val lock = AppLock(settings) { now }
        assertEquals(AppLockStatus.LOADING, lock.status.value)
        val job = lock.follow(backgroundScope)
        assertEquals(AppLockStatus.LOCKED, lock.status.value)
        assertTrue(lock.enabled.first())
        assertTrue(lock.hideInRecents.first())

        settings.setAppLockHideInRecents(false)
        assertFalse(lock.hideInRecents.first())
        settings.setAppLock(false)
        assertEquals(AppLockStatus.UNLOCKED, lock.status.value)
        assertFalse(lock.enabled.first())
        job.cancel()
    }

    @Test
    fun theLastActivityLeavingStartsTheTimeout() = runTest(UnconfinedTestDispatcher()) {
        val settings = FakeSettingsRepository(AppSettings(appLock = true, appLockTimeout = AppLockTimeout.ONE_MINUTE))
        val lock = AppLock(settings) { now }
        lock.start(ApplicationProvider.getApplicationContext<Application>(), backgroundScope)
        lock.authenticationStarted()
        lock.authenticationFinished(success = true)

        val main = Robolectric.buildActivity(Activity::class.java).setup()
        val share = Robolectric.buildActivity(Activity::class.java).setup()
        // One of two activities stops: the app is still in the foreground.
        share.pause().stop()
        now += AppLockTimeout.FIFTEEN_MINUTES.millis
        share.restart().resume()
        assertEquals(AppLockStatus.UNLOCKED, lock.status.value)

        // Both leave for two minutes.
        main.pause().stop()
        share.pause().stop()
        now += 2 * AppLockTimeout.ONE_MINUTE.millis
        main.restart().resume()
        assertEquals(AppLockStatus.LOCKED, lock.status.value)
    }

    @Test
    fun rotatingIsNotABackground() = runTest(UnconfinedTestDispatcher()) {
        val settings = FakeSettingsRepository(AppSettings(appLock = true))
        val lock = AppLock(settings) { now }
        lock.start(ApplicationProvider.getApplicationContext<Application>(), backgroundScope)
        lock.authenticationFinished(success = true)
        val activity = Robolectric.buildActivity(Activity::class.java).setup()
        activity.recreate()
        assertEquals(AppLockStatus.UNLOCKED, lock.status.value)
        activity.pause().stop()
        assertEquals(AppLockStatus.LOCKED, lock.status.value)
    }
}
