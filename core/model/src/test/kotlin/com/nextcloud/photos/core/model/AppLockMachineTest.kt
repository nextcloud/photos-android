/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLockMachineTest {
    private val machine = AppLockMachine()

    private fun assertStatus(expected: AppLockStatus) = assertEquals(expected, machine.status)

    @Test
    fun nothingIsShownBeforeTheSettingsAreRead() = assertStatus(AppLockStatus.LOADING)

    @Test
    fun startsLockedWhenAppLockIsOn() {
        machine.configure(enabled = true, AppLockTimeout.FIVE_MINUTES)
        assertStatus(AppLockStatus.LOCKED)
    }

    @Test
    fun startsUnlockedAndNeverLocksWhenAppLockIsOff() {
        machine.configure(enabled = false, AppLockTimeout.IMMEDIATELY)
        assertStatus(AppLockStatus.UNLOCKED)
        machine.onBackground(now = 0)
        machine.onForeground(now = HOUR)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    @Test
    fun successfulAuthenticationUnlocks() {
        machine.configure(enabled = true, AppLockTimeout.IMMEDIATELY)
        machine.authenticationStarted()
        machine.authenticationFinished(success = false)
        assertStatus(AppLockStatus.LOCKED)
        machine.authenticationStarted()
        machine.authenticationFinished(success = true)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    @Test
    fun immediatelyLocksAsSoonAsTheAppIsInTheBackground() {
        unlocked(AppLockTimeout.IMMEDIATELY)
        machine.onBackground(now = 1_000)
        assertStatus(AppLockStatus.LOCKED)
    }

    @Test
    fun aTimeoutLocksOnlyAfterThatLongInTheBackground() {
        AppLockTimeout.entries.filter { it != AppLockTimeout.IMMEDIATELY }.forEach { timeout ->
            val machine = AppLockMachine().apply {
                configure(enabled = true, timeout)
                authenticationFinished(success = true)
            }
            machine.onBackground(now = 1_000)
            assertEquals(AppLockStatus.UNLOCKED, machine.status)
            machine.onForeground(now = 1_000 + timeout.millis - 1)
            assertEquals(timeout.name, AppLockStatus.UNLOCKED, machine.status)

            machine.onBackground(now = 2 * HOUR)
            machine.onForeground(now = 2 * HOUR + timeout.millis)
            assertEquals(timeout.name, AppLockStatus.LOCKED, machine.status)
        }
    }

    @Test
    fun eachBackgroundCountsOnItsOwn() {
        unlocked(AppLockTimeout.ONE_MINUTE)
        machine.onBackground(now = 0)
        machine.onForeground(now = 40_000)
        machine.onBackground(now = 50_000)
        machine.onForeground(now = 90_000)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    @Test
    fun theDevicePinScreenOfThePromptDoesNotLockAgain() {
        machine.configure(enabled = true, AppLockTimeout.IMMEDIATELY)
        machine.authenticationStarted()
        machine.onBackground(now = 1_000)
        machine.authenticationFinished(success = true)
        machine.onForeground(now = 5_000)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    @Test
    fun turningAppLockOnKeepsTheAppOpenUntilItIsInTheBackground() {
        machine.configure(enabled = false, AppLockTimeout.IMMEDIATELY)
        machine.configure(enabled = true, AppLockTimeout.IMMEDIATELY)
        assertStatus(AppLockStatus.UNLOCKED)
        machine.onBackground(now = 0)
        assertStatus(AppLockStatus.LOCKED)
    }

    @Test
    fun turningAppLockOffUnlocks() {
        machine.configure(enabled = true, AppLockTimeout.FIFTEEN_MINUTES)
        machine.configure(enabled = false, AppLockTimeout.FIFTEEN_MINUTES)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    @Test
    fun aLongerTimeoutAppliesToTheBackgroundUnderWay() {
        unlocked(AppLockTimeout.ONE_MINUTE)
        machine.onBackground(now = 0)
        machine.configure(enabled = true, AppLockTimeout.FIFTEEN_MINUTES)
        machine.onForeground(now = 2 * AppLockTimeout.ONE_MINUTE.millis)
        assertStatus(AppLockStatus.UNLOCKED)
    }

    private fun unlocked(timeout: AppLockTimeout) {
        machine.configure(enabled = true, timeout)
        machine.authenticationStarted()
        machine.authenticationFinished(success = true)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
