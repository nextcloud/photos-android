/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.features

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.DefaultAccountRepository
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.database.accounts.AccountsDatabase
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.features.FeatureService
import com.nextcloud.photos.core.testing.FakeCurrentAccountStore
import com.nextcloud.photos.core.testing.FakeSecretCipher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class ServerFeaturesRepositoryTest {
    private lateinit var database: AccountsDatabase
    private lateinit var accounts: DefaultAccountRepository
    private var now = Instant.parse("2026-12-03T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = now
    }

    // MockK: FeatureService is a concrete network class; a hand-written fake would need a fake android-library client.
    private val featureService = mockk<FeatureService>()
    private lateinit var repository: DefaultServerFeaturesRepository

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AccountsDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        accounts =
            DefaultAccountRepository(
                database.accountDao(),
                FakeSecretCipher(),
                FakeCurrentAccountStore(),
                emptySet(),
                clock,
            )
        repository = DefaultServerFeaturesRepository(
            dao = database.accountDao(),
            accounts = accounts,
            credentials = AccountCredentialsProvider(accounts),
            featureService = featureService,
            clock = clock,
        )
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun detectsOnceAnHourAndStores() = runTest {
        val account = accounts.add(
            NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")),
        )
        coEvery { featureService.detect(any()) } returns ServerFeatures(serverVersion = "33.0.1", trashbin = true)

        repository.refresh(account)
        repository.refresh(account)
        coVerify(exactly = 1) {
            featureService.detect(ClientCredentials.Basic("https://cloud.example.com", "alice", "alice", "pw"))
        }
        assertTrue(repository.observe(account.id).first()!!.trashbin)

        now += Duration.ofMinutes(61)
        repository.refresh(account)
        coVerify(exactly = 2) { featureService.detect(any()) }
    }

    @Test
    fun failureKeepsOldResult() = runTest {
        val account = accounts.add(
            NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")),
        )
        coEvery { featureService.detect(any()) } returns ServerFeatures(serverVersion = "33.0.1")
        repository.refresh(account)

        coEvery { featureService.detect(any()) } throws NetworkException(NetworkFailure.UNREACHABLE)
        val result = repository.refresh(account, force = true)

        assertTrue(result.isFailure)
        assertEquals("33.0.1", repository.observe(account.id).first()?.serverVersion)
    }
}
