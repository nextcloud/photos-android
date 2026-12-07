/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.upload.SourceInfo
import com.nextcloud.photos.core.data.upload.UploadCancellations
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.data.upload.UploadSources
import com.nextcloud.photos.core.database.uploads.UploadsDatabase
import com.nextcloud.photos.core.domain.albums.AlbumNameError
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** The upload sheet's album (AL-4, SPEC §7.17): chosen in an album, from the list, or new; then the queue has it. */
@RunWith(AndroidJUnit4::class)
class UploadViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val accounts = FakeAccountRepository()
    private val credentials = AccountCredentialsProvider(accounts)
    private val databases = LibraryDatabases(context, AccountStorage(context))
    private var photosDav = true
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", photos = PhotosConfig(), photosDav = photosDav))

        override suspend fun refresh(account: Account, force: Boolean) = error("not used")
    }
    private val sources = object : UploadSources {
        override fun describe(uri: String) = SourceInfo(uri.substringAfterLast('/'), "image/jpeg", SIZE, 0)

        override fun persist(uri: String) = true

        override suspend fun stage(uri: String) = uri

        override fun content(uri: String, length: Long): UploadContent = error("not uploaded here")

        override fun release(uri: String, staged: Boolean) = Unit
    }
    private val albumService = FakeAlbumService()
    private val albums = AlbumRepository(
        databases,
        credentials,
        albumService,
        { },
        Clock.systemUTC(),
        AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), Clock.systemUTC()),
    )
    private lateinit var database: UploadsDatabase
    private lateinit var viewModel: UploadViewModel
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, UploadsDatabase::class.java).allowMainThreadQueries().build()
        val queue = UploadQueue(
            database.uploadDao(),
            sources,
            { },
            features,
            UploadCancellations(),
            Clock.systemUTC(),
        )
        account = accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("a", "p")))
        viewModel = UploadViewModel(accounts, queue, mockk(relaxed = true), albums, features)
    }

    @After
    fun tearDown() = runTest {
        databases.cleanUp(account.id)
        database.close()
        Dispatchers.resetMain()
    }

    /** The sheet once [predicate] holds (Room answers on its own threads). */
    private suspend fun awaitSheet(predicate: (UploadSheetState) -> Boolean): UploadSheetState =
        checkNotNull(viewModel.state.first { state -> state.sheet?.let(predicate) == true }.sheet)

    private suspend fun confirmed() {
        viewModel.confirm()
        viewModel.state.first { it.sheet == null }
    }

    private suspend fun queuedAlbums() = database.uploadDao().forAccount(account.id.value).map { it.albumId }

    @Test
    fun fromThisDeviceInAnAlbumHasTheAlbumChosen() = runTest {
        val lisbon = albums.create(account.id, "Lisbon")
        albums.create(account.id, "Garden")
        val collecting = backgroundScope.launchCollect()

        viewModel.open(listOf("content://picker/a.jpg"), listOf("image/jpeg"), copy = false, albumId = lisbon)

        val shown = awaitSheet { it.album != null }
        assertEquals(setOf("Lisbon", "Garden"), shown.albums?.map { it.name }?.toSet())
        assertEquals(UploadAlbum.Existing(lisbon, "Lisbon"), shown.album)
        confirmed()
        assertEquals(listOf<Long?>(lisbon), queuedAlbums())
        collecting.cancel()
    }

    @Test
    fun aShareCanGoIntoANewAlbumCreatedWithTheUpload() = runTest {
        albums.create(account.id, "Lisbon")
        val collecting = backgroundScope.launchCollect()
        viewModel.open(listOf("content://share/a.jpg", "content://share/b.jpg"), listOf(null, null), copy = true)
        assertNull(awaitSheet { it.albums?.isNotEmpty() == true }.album)

        viewModel.openAlbums()
        assertTrue(awaitSheet { it.choosingAlbum }.choosingAlbum)
        assertEquals(AlbumNameError.EXISTS, viewModel.albumNameError("Lisbon"))
        viewModel.newAlbum("Summer ")

        assertEquals(UploadAlbum.New("Summer"), awaitSheet { !it.choosingAlbum }.album)
        // Nothing is created until Upload.
        assertEquals(listOf("Lisbon"), albums.albums(account.id).first().map { it.name })
        confirmed()

        val summer = albums.albums(account.id).first().single { it.name == "Summer" }
        assertEquals(listOf<Long?>(summer.id, summer.id), queuedAlbums())
        collecting.cancel()
    }

    @Test
    fun noAlbumRowWithoutPhotosAlbumsAndNoneByDefault() = runTest {
        photosDav = false
        val collecting = backgroundScope.launchCollect()
        viewModel.open(listOf("content://picker/a.jpg"), listOf("image/jpeg"), copy = false)

        assertNull(awaitSheet { true }.albums)
        confirmed()
        assertEquals(listOf<Long?>(null), queuedAlbums())
        collecting.cancel()
    }

    @Test
    fun anotherAccountDropsTheAlbumChoice() = runTest {
        val lisbon = albums.create(account.id, "Lisbon")
        val other = accounts.add(NewAccount.Own("https://other.example.com", "bob", "Bob", OwnCredentials("b", "p")))
        accounts.setCurrent(account.id)
        val collecting = backgroundScope.launchCollect()
        viewModel.open(listOf("content://picker/a.jpg"), listOf("image/jpeg"), copy = false, albumId = lisbon)
        assertEquals(lisbon, (awaitSheet { it.album != null }.album as? UploadAlbum.Existing)?.id)

        viewModel.chooseAccount(other.id)

        val switched = awaitSheet { it.account.id == other.id && it.albums != null }
        assertNull(switched.album)
        assertEquals(emptyList<AlbumChoice>(), switched.albums)
        databases.cleanUp(other.id)
        collecting.cancel()
    }

    /** The screen's state is shared while subscribed. */
    private fun CoroutineScope.launchCollect() = launch(UnconfinedTestDispatcher()) { viewModel.state.collect { } }

    private companion object {
        const val SIZE = 1000L
    }
}
