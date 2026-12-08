/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.albums.AlbumSharingRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumCollaborator.Type
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** The album share sheet's logic (SH-1, SH-2): load, add, remove, link, search, and what may be offered. */
@RunWith(AndroidJUnit4::class)
class AlbumShareViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val server = FakeAlbumService()
    private val accounts = FakeAccountRepository()
    private val bob = AlbumCollaborator("bob", "Bob", Type.USER)
    private val family = AlbumCollaborator("family", "Family", Type.GROUP)
    private val features = MutableStateFlow<ServerFeatures?>(
        ServerFeatures(serverVersion = "33.0.0", photosDav = true, publicLinks = true),
    )
    private val managed = MutableStateFlow(ManagedConfiguration())
    private val store = ViewModelStore()
    private lateinit var databases: LibraryDatabases
    private lateinit var albums: AlbumRepository
    private lateinit var account: Account
    private lateinit var viewModel: AlbumShareViewModel
    private var albumId = 0L

    @Before
    fun setUp() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        albums = AlbumRepository(
            databases,
            credentials,
            server,
            { },
            Clock.systemUTC(),
            AlbumCoverStore(
                AccountStorage(context),
                databases,
                credentials,
                FakeSharedFileService(),
                Clock.systemUTC(),
            ),
        )
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        server.sharees = listOf(bob, family)
        server.albums["Lisbon"] = mutableListOf()
        albums.refresh(account)
        albumId = albums.albums(account.id).first().single().id
        val factory = viewModelFactory {
            initializer {
                AlbumShareViewModel(
                    accounts,
                    object : ServerFeaturesRepository {
                        override fun observe(id: AccountId): Flow<ServerFeatures?> = features
                        override suspend fun refresh(account: Account, force: Boolean) =
                            Result.success(features.value!!)
                    },
                    object : ManagedConfigurationRepository {
                        override val configuration: Flow<ManagedConfiguration> = managed
                        override fun current() = managed.value
                    },
                    albums,
                    AlbumSharingRepository(databases, credentials, server, albums),
                )
            }
        }
        viewModel = ViewModelProvider(store, factory)[AlbumShareViewModel::class.java]
    }

    @After
    fun tearDown() = runTest(dispatcher) {
        // The ViewModel first: its work must not touch Dispatchers.Main while the next test sets it.
        store.clear()
        databases.cleanUp(account.id)
        Dispatchers.resetMain()
    }

    private suspend fun opened(): AlbumShareUiState {
        viewModel.open(albumId)
        return viewModel.state.first { it.status != AlbumShareUiState.Status.LOADING && it.albumName.isNotEmpty() }
    }

    @Test
    fun sharesWithPeopleAndByLink() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        assertEquals(AlbumShareUiState.Status.READY, opened().status)

        viewModel.add(bob)
        // One change at a time: the sheet waits for the server's answer.
        viewModel.state.first { it.people.isNotEmpty() && !it.working }
        viewModel.setLink(true)

        val state = viewModel.state.first { it.link != null }
        assertEquals(listOf(bob), state.people)
        assertEquals(
            "https://cloud.example.com/index.php/apps/photos/public/${server.nextLinkToken}",
            state.link,
        )
        assertEquals("Lisbon", state.albumName)
        collect.cancel()
    }

    @Test
    fun removingSomeoneKeepsTheLink() = runTest(dispatcher) {
        server.collaborators["Lisbon"] = listOf(bob, AlbumCollaborator("tok", "Public link", Type.LINK))
        val collect = backgroundScope.launchCollect()
        opened()

        viewModel.remove(bob)

        val state = viewModel.state.first { it.people.isEmpty() }
        assertEquals("tok", state.sharing?.linkToken)
        assertEquals(listOf(AlbumCollaborator("tok", "Public link", Type.LINK)), server.collaborators["Lisbon"])
        collect.cancel()
    }

    @Test
    fun searchWaitsForTwoLetters() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        opened()

        viewModel.setQuery("f")
        advanceTimeBy(SEARCH_WAIT)
        assertTrue(viewModel.state.value.results.isEmpty())
        viewModel.setQuery("fa")
        advanceTimeBy(SEARCH_WAIT)

        assertEquals(listOf(family), viewModel.state.first { it.results.isNotEmpty() }.results)
        collect.cancel()
    }

    @Test
    fun noLinkWhenTheOrganizationTurnedExternalSharingOff() = runTest(dispatcher) {
        managed.value = ManagedConfiguration(disableExternalSharing = true)
        val collect = backgroundScope.launchCollect()
        val state = opened()

        viewModel.setLink(true)
        advanceUntilIdle()

        assertEquals(PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION, state.linkAvailability)
        assertTrue(server.calls.none { it.startsWith("share") })
        collect.cancel()
    }

    @Test
    fun noLinkWhenTheServerRequiresAPassword() = runTest(dispatcher) {
        features.value = features.value!!.copy(publicLinkPasswordEnforced = true)
        val collect = backgroundScope.launchCollect()

        assertEquals(PublicLinkAvailability.PROTECTION_REQUIRED, opened().linkAvailability)
        collect.cancel()
    }

    @Test
    fun anExistingLinkCanBeRemovedWhereNewOnesAreNotAllowed() = runTest(dispatcher) {
        managed.value = ManagedConfiguration(disableExternalSharing = true)
        server.collaborators["Lisbon"] = listOf(AlbumCollaborator("tok", "Public link", Type.LINK))
        val collect = backgroundScope.launchCollect()
        opened()

        viewModel.setLink(false)

        assertNull(viewModel.state.first { it.sharing?.linkToken == null }.link)
        collect.cancel()
    }

    @Test
    fun aFailedChangeKeepsWhatTheServerHas() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        opened()
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)

        viewModel.add(bob)

        val state = viewModel.state.first { it.changeFailed != null }
        assertEquals(AlbumShareUiState.ChangeFailure.OFFLINE, state.changeFailed)
        assertTrue(state.people.isEmpty())
        assertFalse(state.working)
        collect.cancel()
    }

    @Test
    fun anAlbumWaitingToSyncIsNotRead() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        val created = albums.create(account.id, "New")

        viewModel.open(created)

        assertEquals(
            AlbumShareUiState.Status.WAITING_FOR_SYNC,
            viewModel.state.first { it.status != AlbumShareUiState.Status.LOADING }.status,
        )
        assertTrue(server.calls.none { it.startsWith("album ") })
        collect.cancel()
    }

    @Test
    fun sharingShowsOnlyWhereTheServerShares() {
        assertTrue(albumSharingAvailable(features.value))
        assertFalse(albumSharingAvailable(features.value!!.copy(sharing = false)))
        assertFalse(albumSharingAvailable(features.value!!.copy(photosDav = false)))
        assertFalse(albumSharingAvailable(null))
    }

    private fun CoroutineScope.launchCollect() = launch { viewModel.state.collect { } }

    private companion object {
        const val SEARCH_WAIT = 400L
    }
}
