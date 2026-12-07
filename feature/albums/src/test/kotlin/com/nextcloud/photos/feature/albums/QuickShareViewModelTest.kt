/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.albums.QuickShareRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeNetworkMonitor
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.albumFile
import com.nextcloud.photos.core.testing.othersAlbumFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** The quick share sheet's logic (SH-4): what it counts, when it may make a link, the link, failures. */
@RunWith(AndroidJUnit4::class)
class QuickShareViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val server = FakeAlbumService(files = (1L..3).associate { "/Photos/IMG_$it.jpg" to albumFile(it) })
    private val accounts = FakeAccountRepository()
    private val network = FakeNetworkMonitor()
    private val features = MutableStateFlow<ServerFeatures?>(
        ServerFeatures(serverVersion = "33.0.0", photosDav = true, publicLinks = true),
    )
    private val managed = MutableStateFlow(ManagedConfiguration())
    private val title = "Shared on 7 Dec 2026"
    private lateinit var databases: LibraryDatabases
    private lateinit var account: Account
    private lateinit var viewModel: QuickShareViewModel

    @Before
    fun setUp() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val clock = Clock.systemUTC()
        val albums = AlbumRepository(
            databases,
            credentials,
            server,
            { },
            clock,
            AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), clock),
        )
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        // Own photos 1 and 2 in an album, and bob's photo 5 in an album he shared (SH-3).
        server.albums["Trip"] = mutableListOf(albumFile(1), albumFile(2))
        server.share("Party", AlbumCollaborator("bob", "Bob", AlbumCollaborator.Type.USER), listOf(othersAlbumFile(5)))
        albums.refresh(account)
        albums.albums(account.id).first().forEach { albums.refreshContent(account, it.id) }
        server.calls.clear()
        viewModel = QuickShareViewModel(
            accounts,
            object : ServerFeaturesRepository {
                override fun observe(id: AccountId): Flow<ServerFeatures?> = features
                override suspend fun refresh(account: Account, force: Boolean) = Result.success(features.value!!)
            },
            object : ManagedConfigurationRepository {
                override val configuration: Flow<ManagedConfiguration> = managed
                override fun current() = managed.value
            },
            network,
            QuickShareRepository(databases, credentials, server, albums, clock),
        )
    }

    @After
    fun tearDown() = runTest(dispatcher) {
        databases.cleanUp(account.id)
        Dispatchers.resetMain()
    }

    private suspend fun opened(ids: List<Long> = listOf(1, 2, 5)): QuickShareUiState {
        viewModel.open(ids, title)
        return viewModel.state.first { it.status == QuickShareUiState.Status.READY }
    }

    @Test
    fun countsTheOwnPhotosAndCreatesTheLink() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        val ready = opened()
        assertEquals(2, ready.own)
        assertEquals(1, ready.notOwn)
        assertTrue(ready.canCreate)

        viewModel.create()

        val done = viewModel.state.first { it.status == QuickShareUiState.Status.DONE }
        assertEquals(title, done.albumName)
        assertEquals("https://cloud.example.com/index.php/apps/photos/public/${server.nextLinkToken}", done.link)
        assertEquals(2, done.own)
        collect.cancel()
    }

    @Test
    fun noLinkWhenTheOrganizationTurnedExternalSharingOff() = runTest(dispatcher) {
        managed.value = ManagedConfiguration(disableExternalSharing = true)
        val collect = backgroundScope.launchCollect()
        val ready = opened()

        viewModel.create()
        advanceUntilIdle()

        assertEquals(PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION, ready.availability)
        assertFalse(ready.canCreate)
        assertTrue(server.calls.isEmpty())
        collect.cancel()
    }

    @Test
    fun noLinkWhenTheServerRequiresAnExpiryDate() = runTest(dispatcher) {
        features.value = features.value!!.copy(publicLinkExpiryEnforced = true)
        val collect = backgroundScope.launchCollect()

        assertEquals(PublicLinkAvailability.PROTECTION_REQUIRED, opened().availability)
        collect.cancel()
    }

    @Test
    fun offlineItWaits() = runTest(dispatcher) {
        network.online.value = false
        val collect = backgroundScope.launchCollect()

        val ready = opened()
        viewModel.create()
        advanceUntilIdle()

        assertFalse(ready.canCreate)
        assertTrue(server.calls.isEmpty())
        collect.cancel()
    }

    @Test
    fun onlySharedPhotosCantBeShared() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()

        val ready = opened(listOf(5))

        assertEquals(0, ready.own)
        assertFalse(ready.canCreate)
        collect.cancel()
    }

    @Test
    fun aFailureIsShownAndCanBeTriedAgain() = runTest(dispatcher) {
        val collect = backgroundScope.launchCollect()
        opened()
        server.failing = { call ->
            NetworkException(NetworkFailure.UNREACHABLE, "offline").takeIf { call.startsWith("share") }
        }

        viewModel.create()

        val failed = viewModel.state.first { it.failure != null }
        assertEquals(QuickShareUiState.Failure.OFFLINE, failed.failure)
        assertEquals(QuickShareUiState.Status.READY, failed.status)
        assertTrue(failed.canCreate)
        assertEquals(setOf("Trip"), server.albums.keys)

        server.failing = { null }
        viewModel.create()
        assertEquals(title, viewModel.state.first { it.status == QuickShareUiState.Status.DONE }.albumName)
        collect.cancel()
    }

    private fun CoroutineScope.launchCollect() = launch { viewModel.state.collect { } }
}
