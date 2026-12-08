/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.applock

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.AppLockMachine
import com.nextcloud.photos.core.model.AppLockStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App lock for the whole process (SPEC §7.25, §12): every activity of the app (launcher, links, notifications, Quick
 * Settings, share target, "Open with") shows nothing while it is locked. Only the UI locks: backup, uploads and sync
 * keep running in the background.
 */
@Singleton
class AppLock(private val settings: SettingsRepository, private val clock: () -> Long) {

    @Inject
    constructor(settings: SettingsRepository) : this(settings, SystemClock::elapsedRealtime)

    private val machine = AppLockMachine()
    private val _status = MutableStateFlow(AppLockStatus.LOADING)

    val status: StateFlow<AppLockStatus> = _status.asStateFlow()

    /** Whether app lock is on: widgets, shortcuts and system search show no content then (SPEC §7.22, §7.23). */
    val enabled: Flow<Boolean> = settings.settings.map { it.appLock }.distinctUntilChanged()

    /** Whether the recent apps must show no picture of the app (FLAG_SECURE, SPEC §7.25). */
    val hideInRecents: Flow<Boolean> =
        settings.settings.map { it.appLock && it.appLockHideInRecents }.distinctUntilChanged()

    private var started = 0

    /** Follows the settings and the app's activities; called once by the application. */
    fun start(application: Application, scope: CoroutineScope) {
        follow(scope)
        application.registerActivityLifecycleCallbacks(Activities())
    }

    /** Follows the settings (without [start]'s activities in tests). */
    fun follow(scope: CoroutineScope) = scope.launch {
        settings.settings.collect { update { configure(it.appLock, it.appLockTimeout) } }
    }

    /** No activity of the app is visible any more. */
    fun onBackground() = update { onBackground(clock()) }

    /** An activity of the app is visible again. */
    fun onForeground() = update { onForeground(clock()) }

    /** The prompt opens: it may put the app in the background (the device's PIN screen), which does not count. */
    fun authenticationStarted() = update { authenticationStarted() }

    fun authenticationFinished(success: Boolean) = update { authenticationFinished(success) }

    private inline fun update(change: AppLockMachine.() -> Unit) {
        synchronized(machine) {
            machine.change()
            _status.value = machine.status
        }
    }

    /** Counts the started activities; a configuration change (rotation) is not a trip to the background. */
    private inner class Activities : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            if (started++ == 0) onForeground()
        }

        override fun onActivityStopped(activity: Activity) {
            started--
            if (started == 0 && !activity.isChangingConfigurations) onBackground()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
