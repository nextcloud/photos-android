/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.database.accounts.AccountsDatabase
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.testing.FakeCurrentAccountStore
import com.nextcloud.photos.core.testing.FakeSecretCipher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class DefaultAccountRepositoryTest {
    private lateinit var database: AccountsDatabase
    private val cipher = FakeSecretCipher()
    private val currentStore = FakeCurrentAccountStore()
    private val cleanedUp = mutableListOf<AccountId>()
    private lateinit var repository: DefaultAccountRepository

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AccountsDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = DefaultAccountRepository(
            dao = database.accountDao(),
            cipher = cipher,
            currentStore = currentStore,
            cleanups = setOf(AccountCleanup { cleanedUp += it }),
            clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        )
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun ownAccountStoresOnlyEncryptedPassword() = runTest {
        val account = repository.add(own("https://cloud.example.com/", "alice", "secret"))

        assertEquals("https://cloud.example.com", account.serverUrl)
        assertEquals(AccountKind.OWN, account.kind)
        val row = database.accountDao().get(account.id.value)!!
        assertFalse(row.passwordCiphertext!!.contentEquals("secret".toByteArray()))
        assertEquals("secret", repository.ownCredentials(account.id)?.appPassword)
    }

    @Test
    fun newAccountBecomesCurrent() = runTest {
        assertNull(repository.currentAccount.first())
        val first = repository.add(own("https://a.example.com", "alice", "1"))
        assertEquals(first.id, repository.currentAccount.first()?.id)
        val second = repository.add(own("https://b.example.com", "bob", "2"))
        assertEquals(second.id, repository.currentAccount.first()?.id)
        repository.setCurrent(first.id)
        assertEquals(first.id, repository.currentAccount.first()?.id)
        assertEquals(listOf(first.id, second.id), repository.accounts.first().map { it.id })
    }

    /**
     * At app start the accounts table answers before the stored choice (DataStore reads a file): the first account
     * must not show for a moment before the chosen one (the Library would read its index first, then the other's).
     */
    @Test
    fun appStartGivesTheChosenAccountFirst() = runTest {
        repository.add(own("https://a.example.com", "alice", "1"))
        val second = repository.add(own("https://b.example.com", "bob", "2"))
        val slowStore = object : CurrentAccountStore {
            override val currentId: Flow<String?> = flow {
                delay(STORE_READ_MILLIS)
                emit(second.id.value)
            }

            override suspend fun setCurrentId(id: String?) = Unit
        }
        val started = DefaultAccountRepository(
            dao = database.accountDao(),
            cipher = cipher,
            currentStore = slowStore,
            cleanups = emptySet(),
            clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        )

        assertEquals(listOf(second.id), started.currentAccount.take(1).toList().map { it?.id })
    }

    @Test
    fun signingInAgainKeepsTheAccountId() = runTest {
        val first = repository.add(own("https://cloud.example.com", "alice", "old"))
        val again = repository.add(own("https://cloud.example.com", "alice", "new"))

        assertEquals(first.id, again.id)
        assertEquals("new", repository.ownCredentials(first.id)?.appPassword)
        assertEquals(1, database.accountDao().getAll().size)
    }

    @Test
    fun ssoAccountHasNoPassword() = runTest {
        val account = repository.add(
            NewAccount.Sso(
                serverUrl = "https://cloud.example.com",
                userId = "alice",
                displayName = "Alice",
                loginName = "alice",
                ssoAccountName = "alice@cloud.example.com",
            ),
        )
        assertEquals(AccountKind.SSO, account.kind)
        assertEquals("alice@cloud.example.com", account.ssoAccountName)
        assertNull(repository.ownCredentials(account.id))
        assertTrue(cipher.keys.isEmpty())
    }

    @Test
    fun removeRunsCleanupsDeletesKeyAndSwitchesAccount() = runTest {
        val first = repository.add(own("https://a.example.com", "alice", "1"))
        val second = repository.add(own("https://b.example.com", "bob", "2"))

        repository.remove(second.id)

        assertEquals(listOf(second.id), cleanedUp)
        assertNull(repository.get(second.id))
        assertEquals(1, cipher.keys.size)
        assertEquals(first.id.value, currentStore.currentId.value)
    }

    @Test
    fun sealedSecretRoundTrip() {
        val sealed = cipher.encrypt("a", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), cipher.decrypt("a", sealed))
    }

    private fun own(server: String, login: String, password: String) = NewAccount.Own(
        serverUrl = server,
        userId = login,
        displayName = login.replaceFirstChar { it.uppercase() },
        credentials = OwnCredentials(login, password),
    )

    private companion object {
        const val STORE_READ_MILLIS = 50L
    }
}
