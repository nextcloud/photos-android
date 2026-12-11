/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.testAccount
import com.nextcloud.photos.tv.slideshow.TvSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Several accounts on the TV: Settings › Accounts, "Add account" and the family album of each account. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class TvAccountsTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun root(accounts: FakeAccountRepository) =
        TvRootViewModel(accounts, CertificateTrust(ApplicationProvider.getApplicationContext()))

    @Test
    fun addingAnAccountShowsTheLoginOverTheAccountUntilCancelledOrDone() = runTest(dispatcher) {
        val accounts = FakeAccountRepository(listOf(testAccount(1)))
        val root = root(accounts)
        assertEquals(TvRootState.SignedIn(testAccount(1)), root.state.value)

        root.addAccount()
        val first = root.state.value as TvRootState.AddingAccount
        root.cancelAdding()
        assertEquals(TvRootState.SignedIn(testAccount(1)), root.state.value)

        // Each "Add account" is a fresh login.
        root.addAccount()
        val second = root.state.value as TvRootState.AddingAccount
        assertNotEquals(first.attempt, second.attempt)
        val added = accounts.add(NewAccount.Own("https://other.example.com", "bob", "Bob", OwnCredentials("bob", "pw")))
        root.cancelAdding()
        assertEquals(TvRootState.SignedIn(added), root.state.value)

        accounts.setCurrent(testAccount(1).id)
        assertEquals(TvRootState.SignedIn(testAccount(1)), root.state.value)
    }

    @Test
    fun everySignOutIsAFreshLogin() = runTest(dispatcher) {
        val accounts = FakeAccountRepository(listOf(testAccount(1)))
        val root = root(accounts)
        accounts.remove(testAccount(1).id)
        val first = root.state.value as TvRootState.SignedOut
        accounts.add(NewAccount.Own("https://cloud.example.com", "user1", "User 1", OwnCredentials("user1", "pw")))
        accounts.remove(accounts.get(testAccount(1).id)!!.id)
        val second = root.state.value as TvRootState.SignedOut
        assertNotEquals(first.attempt, second.attempt)
    }

    @Test
    fun theFamilyAlbumBelongsToItsAccount() {
        val store = TvSettingsStore(ApplicationProvider.getApplicationContext())
        val one = testAccount(1).id
        val two = testAccount(2).id
        store.setFamilyAlbum(one, 3)
        assertEquals(3L, store.settings.value.familyAlbumId(one))
        // Album ids are per account: the other account has none.
        assertNull(store.settings.value.familyAlbumId(two))
        store.setInterval(10)

        // Logging out of the other account keeps it; of its own account, it goes, the other settings stay.
        store.forget(two)
        assertEquals(3L, store.settings.value.familyAlbumId(one))
        store.forget(one)
        assertNull(store.settings.value.familyAlbumId(one))
        assertEquals(10, store.settings.value.intervalSeconds)
        // And it is read back that way.
        store.setFamilyAlbum(two, 5)
        val again = TvSettingsStore(ApplicationProvider.getApplicationContext())
        assertEquals(5L, again.settings.value.familyAlbumId(two))
        assertNull(again.settings.value.familyAlbumId(one))
    }
}
