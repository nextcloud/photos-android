/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Back up now" of the launcher and the assistant (SPEC §7.23, as iOS `BackUpNowIntent`). */
class BackUpNowTest {
    private val account = testAccount(1)
    private val started = mutableListOf<AccountId>()
    private val commands = object : BackupCommands {
        override suspend fun pause(account: AccountId) = Unit

        override suspend fun resume(account: AccountId) = Unit

        override suspend fun backUpNow(account: AccountId) {
            started += account
        }

        override suspend fun backUp(account: AccountId, mediaStoreIds: Collection<Long>) = Unit
    }

    private fun backUpNow(
        phase: BackupPhase,
        accounts: FakeAccountRepository = FakeAccountRepository(listOf(account)),
    ) = BackUpNow(accounts, { flowOf(BackupStatus(phase)) }, commands)

    @Test
    fun aRunStartsForTheAccountShownAlsoWhenPaused() = runTest {
        assertTrue(backUpNow(BackupPhase.UP_TO_DATE)())
        assertTrue(backUpNow(BackupPhase.PAUSED)())
        assertEquals(listOf(account.id, account.id), started)
    }

    @Test
    fun backupThatIsOffIsNotTurnedOnFromHere() = runTest {
        assertFalse(backUpNow(BackupPhase.OFF)())
        assertFalse(backUpNow(BackupPhase.MANAGED_OFF)())
        assertFalse(backUpNow(BackupPhase.NO_PERMISSION)())
        assertFalse(backUpNow(BackupPhase.UP_TO_DATE, FakeAccountRepository())())
        assertTrue(started.isEmpty())
    }
}
