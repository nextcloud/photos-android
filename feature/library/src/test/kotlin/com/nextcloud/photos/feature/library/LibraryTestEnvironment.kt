/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeNetworkMonitor
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Clock

/** The real index, sync engine and outbox of one account over a fake server and network, for ViewModel tests. */
class LibraryTestEnvironment {
    val server = FakePhotoIndexService()
    val network = FakeNetworkMonitor()
    val accounts = FakeAccountRepository()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    val databases = LibraryDatabases(context, AccountStorage(context))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", photos = PhotosConfig()))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", photos = PhotosConfig()))
    }
    private val credentials = AccountCredentialsProvider(accounts)

    // MockK: RemoteWipeService wraps android-library operations; these tests never get a 401.
    private val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
    val repository = LibraryRepository(databases)
    val sync = LibrarySync(databases, features, credentials, server, health, Clock.systemUTC())
    val outbox = Outbox(databases, credentials, FakeFileOperations(), { }, Clock.systemUTC())

    suspend fun signIn(): Account =
        accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))

    suspend fun cleanUp(account: Account) = databases.cleanUp(account.id)
}
