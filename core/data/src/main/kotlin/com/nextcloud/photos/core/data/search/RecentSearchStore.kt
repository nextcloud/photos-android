/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.search.RecentSearches
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.SearchFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The recent searches of each account (SPEC §7.7, as iOS `RecentSearches`), kept on the device in the account's folder
 * (`recent-searches.json`), so they go with the account. Never uploaded.
 */
@Singleton
class RecentSearchStore @Inject constructor(private val storage: AccountStorage) {
    private val states = ConcurrentHashMap<AccountId, MutableStateFlow<RecentSearches>>()
    private val lock = Mutex()

    fun recents(account: AccountId): Flow<RecentSearches> = flow { emitAll(state(account)) }

    /** Puts a search on top (at most [RecentSearches.LIMIT] are kept). */
    suspend fun add(account: AccountId, filters: List<SearchFilter>) = change(account) { it.add(filters) }

    suspend fun remove(account: AccountId, filters: List<SearchFilter>) = change(account) { it.remove(filters) }

    suspend fun clear(account: AccountId) = change(account) { RecentSearches() }

    private suspend fun change(account: AccountId, change: (RecentSearches) -> RecentSearches) {
        val state = state(account)
        lock.withLock {
            val before = state.value
            state.update(change)
            if (state.value != before) save(account, state.value)
        }
    }

    private suspend fun state(account: AccountId): MutableStateFlow<RecentSearches> =
        states[account] ?: withContext(Dispatchers.IO) {
            val text = runCatching { file(account).takeIf { it.exists() }?.readText() }.getOrNull()
            val recents = RecentSearches(text?.let(SearchFilter::decodeSearches).orEmpty().take(RecentSearches.LIMIT))
            states.getOrPut(account) { MutableStateFlow(recents) }
        }

    private suspend fun save(account: AccountId, recents: RecentSearches) = withContext(Dispatchers.IO) {
        runCatching {
            val file = file(account)
            if (recents.isEmpty) {
                file.delete()
            } else {
                file.parentFile?.mkdirs()
                val temporary = File(file.path + ".tmp")
                temporary.writeText(SearchFilter.encodeSearches(recents.entries))
                temporary.renameTo(file)
            }
        }.onFailure { PhotosLog.w(TAG, "Could not store the recent searches", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    private companion object {
        const val FILE_NAME = "recent-searches.json"
        const val TAG = "RecentSearches"
    }
}
