/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * How long the app may be in the background before app lock asks again (SPEC §7.25, as iOS: immediately, 1, 5 and
 * 15 minutes).
 */
enum class AppLockTimeout(val millis: Long) {
    IMMEDIATELY(0),
    ONE_MINUTE(MINUTE),
    FIVE_MINUTES(FIVE * MINUTE),
    FIFTEEN_MINUTES(FIFTEEN * MINUTE),
}

private const val MINUTE = 60_000L
private const val FIVE = 5
private const val FIFTEEN = 15

/** Whether the app shows anything of the library (SPEC §7.25, §12). */
enum class AppLockStatus {
    /** The settings are not read yet: nothing is shown, so a locked app never flashes its content. */
    LOADING,

    LOCKED,

    UNLOCKED,
}

/**
 * App lock's state machine (SPEC §7.25): locked at app start and after the app was in the background for at least the
 * timeout; unlocked by a successful authentication. Times are a monotonic clock in milliseconds (elapsed realtime), so
 * changing the device's clock does not skip the lock.
 *
 * The prompt itself may put the app in the background (the device's PIN screen on older Android versions): while
 * authentication runs, the background does not count.
 */
class AppLockMachine {
    var status: AppLockStatus = AppLockStatus.LOADING
        private set

    var enabled: Boolean = false
        private set

    private var timeout = AppLockTimeout.IMMEDIATELY
    private var backgroundSince: Long? = null
    private var authenticating = false

    /**
     * The settings were read or changed. The first time decides the start: locked when app lock is on. Later, turning
     * app lock off unlocks; turning it on keeps the app open (the user just authenticated to turn it on).
     */
    fun configure(enabled: Boolean, timeout: AppLockTimeout) {
        val first = status == AppLockStatus.LOADING
        this.enabled = enabled
        this.timeout = timeout
        if (first) {
            status = if (enabled) AppLockStatus.LOCKED else AppLockStatus.UNLOCKED
        } else if (!enabled) {
            status = AppLockStatus.UNLOCKED
            backgroundSince = null
        }
    }

    /** No screen of the app is visible any more. With [AppLockTimeout.IMMEDIATELY] the app locks at once. */
    fun onBackground(now: Long) {
        if (!enabled || authenticating || status != AppLockStatus.UNLOCKED) return
        if (timeout == AppLockTimeout.IMMEDIATELY) {
            status = AppLockStatus.LOCKED
        } else {
            backgroundSince = now
        }
    }

    /** A screen of the app is visible again: locked when the app was away for the timeout or longer. */
    fun onForeground(now: Long) {
        val since = backgroundSince ?: return
        backgroundSince = null
        if (enabled && status == AppLockStatus.UNLOCKED && now - since >= timeout.millis) {
            status = AppLockStatus.LOCKED
        }
    }

    fun authenticationStarted() {
        authenticating = true
    }

    /** The prompt closed; [success] unlocks the app. */
    fun authenticationFinished(success: Boolean) {
        authenticating = false
        if (success) {
            backgroundSince = null
            if (status == AppLockStatus.LOCKED) status = AppLockStatus.UNLOCKED
        }
    }
}
