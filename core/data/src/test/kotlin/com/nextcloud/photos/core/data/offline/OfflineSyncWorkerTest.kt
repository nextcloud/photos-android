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
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeOfflineDownloader
import com.nextcloud.photos.core.testing.FakeOfflineScheduler
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** The WorkManager job of the offline files (SPEC §7.19), with a fake server. */
@RunWith(AndroidJUnit4::class)
class OfflineSyncWorkerTest {
    private val account = Account(AccountId("worker-test"), AccountKind.OWN, "https://cloud.example.com", "a", "a", "A")
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val databases = LibraryDatabases(context, storage)
    private val downloader = FakeOfflineDownloader()
    private val store = OfflineStore(databases, storage, FakeOfflineScheduler(), Clock.systemUTC())
    private val sync = OfflineSync(databases, store, downloader, FakeSettingsRepository()) { _, _ -> true }
    private val accounts = FakeAccountRepository(listOf(account))

    @Before
    fun setUp() = runTest {
        databases.get(account.id).mediaDao().upsert(listOf(remotePhoto(1).toEntityForTest()))
        store.pin(account.id, listOf(1))
    }

    @After
    fun tearDown() = runTest { storage.cleanUp(account.id) }

    private fun worker(accountId: String? = account.id.value) = TestListenableWorkerBuilder<OfflineSyncWorker>(context)
        .setInputData(accountId?.let { workDataOf(OfflineSyncWorker.ACCOUNT to it) } ?: workDataOf())
        .setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = OfflineSyncWorker(appContext, workerParameters, accounts, sync)
            },
        )
        .build()

    @Test
    fun downloadsThePinnedFiles() = runTest {
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertTrue(store.copy(account.id, 1) != null)
    }

    @Test
    fun aConnectionProblemIsRetried() = runTest {
        downloader.failures[1] = NetworkException(NetworkFailure.UNREACHABLE)

        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
    }

    @Test
    fun aRemovedAccountEndsTheJob() = runTest {
        assertEquals(ListenableWorker.Result.success(), worker(accountId = "gone").doWork())
        assertTrue(downloader.downloads.isEmpty())
    }

    @Test
    fun aJobWithoutAccountFails() = runTest {
        assertEquals(ListenableWorker.Result.failure(), worker(accountId = null).doWork())
    }
}
