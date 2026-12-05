/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.PhotosConfigService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** AL-1, AL-2: the orders are the web app's where the server has the setting, else the device's. */
@RunWith(AndroidJUnit4::class)
class AlbumSortOrdersTest {
    private val settings = FakeSettingsRepository()
    private val stored = MutableStateFlow(ServerFeatures("33.0.0"))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = stored

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> {
            refreshes++
            stored.update { it.copy(photos = it.photos.copy(albumsSortOrder = server["albumsSortOrder"])) }
            return Result.success(stored.value)
        }
    }
    private var refreshes = 0
    private val server = mutableMapOf<String, String>()
    private val config = mockk<PhotosConfigService>().also {
        coEvery { it.setAlbumSortOrder(any(), any(), any()) } answers {
            server[if (secondArg()) "albumPhotosSortOrder" else "albumsSortOrder"] = thirdArg()
        }
    }
    private val accounts = FakeAccountRepository()
    private val orders = AlbumSortOrders(settings, features, config, AccountCredentialsProvider(accounts))

    private suspend fun account() =
        accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))

    @Test
    fun withoutTheServerSettingTheDeviceRemembersIt() = runTest {
        val account = account()
        assertEquals(AlbumSortOrder.RECENT, orders.albums(account.id).first())
        assertEquals(AlbumPhotosSortOrder.OLDEST, orders.photos(account.id).first())

        orders.setAlbums(account, AlbumSortOrder.NAME)
        orders.setPhotos(account, AlbumPhotosSortOrder.NEWEST)

        assertEquals(AlbumSortOrder.NAME, orders.albums(account.id).first())
        assertEquals(AlbumPhotosSortOrder.NEWEST, orders.photos(account.id).first())
        coVerify(exactly = 0) { config.setAlbumSortOrder(any(), any(), any()) }
    }

    @Test
    fun theWebAppsSettingWinsAndChangesAreWrittenThere() = runTest {
        val account = account()
        stored.value = ServerFeatures("33.0.0", photos = PhotosConfig(albumsSortOrder = "name"))
        assertEquals(AlbumSortOrder.NAME, orders.albums(account.id).first())

        orders.setAlbums(account, AlbumSortOrder.DATE)

        assertEquals("date", server["albumsSortOrder"])
        assertEquals(1, refreshes)
        assertEquals(AlbumSortOrder.DATE, orders.albums(account.id).first())
        // Changed in the web app later: shown here after the next detection.
        stored.update { it.copy(photos = it.photos.copy(albumsSortOrder = "recent")) }
        assertEquals(AlbumSortOrder.RECENT, orders.albums(account.id).first())
    }

    @Test
    fun offlineTheChoiceShowsAndIsWrittenWithTheNextChange() = runTest {
        val account = account()
        stored.value = ServerFeatures("33.0.0", photos = PhotosConfig(albumsSortOrder = "name"))
        coEvery { config.setAlbumSortOrder(any(), any(), any()) } throws
            NetworkException(NetworkFailure.UNREACHABLE)

        orders.setAlbums(account, AlbumSortOrder.DATE)

        assertEquals(AlbumSortOrder.DATE, orders.albums(account.id).first())
        assertEquals(0, refreshes)
    }
}
