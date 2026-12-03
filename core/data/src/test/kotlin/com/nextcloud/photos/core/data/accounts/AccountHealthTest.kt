/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.RemoteWipeService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountHealthTest {
    private val repository = FakeAccountRepository()

    // MockK: RemoteWipeService wraps android-library operations that need a real client.
    private val remoteWipe = mockk<RemoteWipeService>(relaxed = true)
    private val health = AccountHealth(repository, AccountCredentialsProvider(repository), remoteWipe)

    private suspend fun addAccount() =
        repository.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))

    @Test
    fun remoteWipeRemovesAccountAndConfirms() = runTest {
        val account = addAccount()
        coEvery { remoteWipe.isWipeRequested(any()) } returns true

        assertEquals(UnauthorizedOutcome.WIPED, health.onUnauthorized(account))

        assertNull(repository.get(account.id))
        assertEquals(listOf(account.id), repository.removed)
        coVerify {
            remoteWipe.confirmWipe(ClientCredentials.Basic("https://cloud.example.com", "alice", "alice", "pw"))
        }
        assertTrue(health.needsLogin.value.isEmpty())
    }

    @Test
    fun revokedPasswordNeedsLogin() = runTest {
        val account = addAccount()
        coEvery { remoteWipe.isWipeRequested(any()) } returns false

        assertEquals(UnauthorizedOutcome.NEEDS_LOGIN, health.onUnauthorized(account))

        assertEquals(account, repository.accounts.first().single())
        assertEquals(setOf(account.id), health.needsLogin.value)
        coVerify(exactly = 0) { remoteWipe.confirmWipe(any()) }
    }

    @Test
    fun guardHandlesUnauthorizedAndClearsOnSuccess() = runTest {
        val account = addAccount()
        coEvery { remoteWipe.isWipeRequested(any()) } returns false

        assertThrows(NetworkException::class.java) {
            kotlinx.coroutines.runBlocking {
                health.guard(account) { throw NetworkException(NetworkFailure.UNAUTHORIZED) }
            }
        }
        assertEquals(setOf(account.id), health.needsLogin.value)

        health.guard(account) { "ok" }
        assertTrue(health.needsLogin.value.isEmpty())
    }
}
