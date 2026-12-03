/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import android.content.Context
import androidx.room.Room
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** One [LibraryDatabase] per account, opened on first use (SPEC §4.3). */
@Singleton
class LibraryDatabases @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val storage: AccountStorage,
) : AccountCleanup {
    private val open = ConcurrentHashMap<AccountId, LibraryDatabase>()

    fun get(id: AccountId): LibraryDatabase = open.getOrPut(id) {
        val file = File(storage.filesDir(id).apply { mkdirs() }, LibraryDatabase.FILE_NAME)
        Room.databaseBuilder(context, LibraryDatabase::class.java, file.absolutePath).build()
    }

    override suspend fun cleanUp(accountId: AccountId) {
        open.remove(accountId)?.close()
        File(storage.filesDir(accountId), LibraryDatabase.FILE_NAME).let { db ->
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).forEach { it.delete() }
        }
    }
}
