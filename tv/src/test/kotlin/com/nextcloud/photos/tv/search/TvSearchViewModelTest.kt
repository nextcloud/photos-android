/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.search

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.search.RecentSearchStore
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakePeopleService
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.remotePhoto
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** The TV's search: the phone's suggestions, sentences and SQL over the index, recent searches. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class TvSearchViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = FakePhotoIndexService()
    private val accounts = FakeAccountRepository()
    private val databases = LibraryDatabases(context, AccountStorage(context))
    private val credentials = AccountCredentialsProvider(accounts)
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", photos = PhotosConfig()))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", photos = PhotosConfig()))
    }

    // MockK: RemoteWipeService wraps android-library operations; these tests never get a 401.
    private val sync = LibrarySync(
        databases,
        features,
        credentials,
        server,
        AccountHealth(accounts, credentials, mockk(relaxed = true)),
        Clock.systemUTC(),
    )
    private val recents = RecentSearchStore(AccountStorage(context))
    private lateinit var account: Account

    private fun viewModel() = TvSearchViewModel(
        accounts,
        LibraryRepository(databases),
        PeopleRepository(databases, credentials, FakePeopleService(), Clock.systemUTC()),
        AlbumRepository(
            databases,
            credentials,
            FakeAlbumService(),
            { },
            Clock.systemUTC(),
            AlbumCoverStore(
                AccountStorage(context),
                databases,
                credentials,
                FakeSharedFileService(),
                Clock.systemUTC(),
            ),
        ),
        recents,
        context,
    )

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        server.put(
            remotePhoto(1, path = "/Photos/Lisbon/IMG_1.jpg"),
            remotePhoto(2, path = "/Photos/Porto/IMG_2.jpg"),
            remotePhoto(3, path = "/Photos/Lisbon/VID_3.mp4", mimeType = "video/mp4"),
        )
        sync.sync(account, SyncReason.LAUNCH)
    }

    @After
    fun tearDown() = runTest {
        databases.cleanUp(account.id)
        Dispatchers.resetMain()
    }

    @Test
    fun typedWordsBecomeAChipAndFindTheirPhotos() = runTest {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        vm.setQuery("lisbon")
        vm.commit()
        val state = vm.state.first { it.searched }
        assertEquals("", state.query)
        assertEquals(listOf(1L, 3L), state.results.map { it.fileId }.sorted())
    }

    @Test
    fun aSentenceIsReadAsSeveralChipsAndTheSearchIsRemembered() = runTest {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect {} }
        vm.setQuery("videos lisbon")
        val typing = vm.state.first { it.understood.isNotEmpty() }
        assertTrue(SearchFilter.Videos in typing.understood)
        vm.commit()
        val state = vm.state.first { it.searched }
        assertEquals(listOf(3L), state.results.map { it.fileId })
        assertEquals(state.filters, vm.state.first { it.recents.isNotEmpty() }.recents.first())

        // A chip taken away searches again; Clear goes back to the start.
        vm.remove(SearchFilter.Videos)
        val fewer = vm.state.first { it.searched && it.filters.size == 1 }
        assertEquals(listOf(1L, 3L), fewer.results.map { it.fileId }.sorted())
        vm.clear()
        assertTrue(vm.state.first { it.filters.isEmpty() }.results.isEmpty())
    }
}
