/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.network.AuthenticatedHttpClients
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeOfflineDownloader
import com.nextcloud.photos.core.testing.FakeOfflineScheduler
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * Share, save and the viewer's original use the copy kept offline without the network (SPEC §7.19). The account has
 * no stored password, so any download would fail.
 */
@RunWith(AndroidJUnit4::class)
class OfflineOriginalsTest {
    private val account =
        Account(AccountId("originals-test"), AccountKind.OWN, "https://cloud.example.com", "a", "a", "A")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val databases = LibraryDatabases(context, storage)
    private val store = OfflineStore(databases, storage, FakeOfflineScheduler(), Clock.systemUTC())
    private val sync = OfflineSync(databases, store, FakeOfflineDownloader(), FakeSettingsRepository()) { _, _ -> true }
    private val accounts = FakeAccountRepository(listOf(account))
    private val http = AccountHttp(
        AccountCredentialsProvider(accounts),
        AuthenticatedHttpClients(NextcloudClientFactory(context, SsoAccounts(context))),
    )
    private val originals = Originals(http, storage, store)

    @After
    fun tearDown() = runTest { storage.cleanUp(account.id) }

    @Test
    fun anOriginalKeptOfflineIsUsedWithoutDownloading() = runTest {
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(1).toEntityForTest()))
        store.pin(account.id, listOf(1))
        sync.run(account)
        val item = LibraryRepository(databases).items(account.id, listOf(1)).single()

        val file = originals.get(account, item)

        assertEquals(store.copy(account.id, 1)?.file, file)
        assertEquals(0L, originals.cacheBytes(account.id))
    }

    @Test
    fun anOutdatedCopyIsNotUsedAsTheOriginal() = runTest {
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(1).toEntityForTest()))
        store.pin(account.id, listOf(1))
        sync.run(account)
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(1).toEntityForTest().copy(etag = "new")))
        val item = LibraryRepository(databases).items(account.id, listOf(1)).single()

        val result = runCatching { originals.get(account, item) }

        assertTrue(result.exceptionOrNull() is NetworkException)
    }
}
