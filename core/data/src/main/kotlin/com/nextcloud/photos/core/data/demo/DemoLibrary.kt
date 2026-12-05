/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.demo

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.DEMO_SERVER_URL
import com.nextcloud.photos.core.model.isDemo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The benchmarks' synthetic library (SPEC §13): an account on [DEMO_SERVER_URL] whose index holds [DemoItems]. Only the
 * benchmark build types of the app call this (`BuildConfig.DEMO_MODE`); the account is never synced.
 */
@Singleton
class DemoLibrary @Inject constructor(
    private val accounts: AccountRepository,
    private val databases: LibraryDatabases,
) {
    /** Makes the demo account current with exactly [count] photos; writes the index only when the count differs. */
    suspend fun open(count: Int): Account = mutex.withLock {
        val account = accounts.accounts.first().firstOrNull { it.isDemo }
            ?.also { accounts.setCurrent(it.id) }
            ?: accounts.add(
                NewAccount.Own(
                    serverUrl = DEMO_SERVER_URL,
                    userId = DEMO_USER,
                    displayName = DEMO_USER,
                    credentials = OwnCredentials(DEMO_USER, DEMO_USER),
                ),
            )
        val db = databases.get(account.id)
        if (db.mediaDao().observeCount().first() != count) {
            PhotosLog.i(TAG, "Writing $count synthetic photos")
            withContext(Dispatchers.IO) { db.clearAllTables() }
            db.withTransaction {
                DemoItems.generate(count).chunked(BATCH).forEach { db.mediaDao().upsert(it) }
            }
        }
        account
    }

    /** One launch at a time: a second launch while the index is written waits for it. */
    private val mutex = Mutex()

    private companion object {
        const val TAG = "DemoLibrary"
        const val DEMO_USER = "demo"
        const val BATCH = 2_000
    }
}
