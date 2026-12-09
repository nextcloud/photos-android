/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.SmartAlbumList
import com.nextcloud.photos.core.model.SmartRule
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.SharedFileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The smart albums (SR-5), shared with the iOS app and the user's other devices through
 * `/.nextcloud-photos/smart-albums.json` (SPEC §7.7, §11, iOS `OrganizeModel`): a copy on the device is used at
 * once; the file is read when the smart albums are shown (at most every [REFRESH_INTERVAL_MS]) and written after a
 * change with `If-Match` (`If-None-Match: *` for the first version). On 412 the newer file is read, merged record
 * by record and written again. Changes made offline go up with the next read; unknown fields are kept.
 */
@Singleton
class SmartAlbumStore @Inject constructor(
    private val storage: AccountStorage,
    private val credentials: AccountCredentialsProvider,
    private val files: SharedFileService,
    private val clock: Clock,
) {
    private class State(list: SmartAlbumList) {
        val list = MutableStateFlow(list)
        var etag: String? = null
        var fetchedAt: Long? = null
        val lock = Mutex()
    }

    private val states = ConcurrentHashMap<AccountId, State>()

    /** The smart albums that are not deleted, by name. */
    fun albums(account: AccountId): Flow<List<SmartAlbum>> = flow {
        emitAll(state(account).list.map { list -> list.live.sortedBy { it.name.lowercase() } })
    }

    suspend fun album(account: AccountId, id: String): SmartAlbum? = state(account).list.value.live.firstOrNull {
        it.id ==
            id
    }

    /** Takes in what other devices saved; failures (offline, an unreadable file) keep the albums on the device. */
    suspend fun refresh(account: Account, force: Boolean = false) {
        val state = state(account.id)
        state.lock.withLock {
            val last = state.fetchedAt
            if (!force && last != null && clock.millis() - last < REFRESH_INTERVAL_MS) return
            quietly("read") { pull(account, state) }
        }
    }

    /** Saves a new smart album; it is on the device at once and in the user's files when the server can be reached. */
    suspend fun create(account: Account, name: String, rule: SmartRule): SmartAlbum {
        val album = SmartAlbum.create(name, rule, now())
        change(account) { it.upsert(album) }
        return album
    }

    suspend fun rename(account: Account, id: String, name: String) = change(account) { list ->
        list.albums.firstOrNull { it.id == id }?.let { list.upsert(it.renamed(name, list.stamp(id, now()))) } ?: list
    }

    suspend fun delete(account: Account, id: String) = change(account) { list ->
        list.albums.firstOrNull { it.id == id }?.let { list.upsert(it.deleted(list.stamp(id, now()))) } ?: list
    }

    private suspend fun change(account: Account, update: (SmartAlbumList) -> SmartAlbumList) {
        val state = state(account.id)
        state.lock.withLock {
            state.list.value = update(state.list.value)
            saveLocally(account.id, state.list.value)
            quietly("save") {
                // The version on the server is read first, so a change from another device is not lost.
                if (state.fetchedAt == null) pull(account, state) else push(account, state)
            }
        }
    }

    private suspend fun pull(account: Account, state: State) {
        val file = files.read(credentials.credentials(account), SmartAlbumList.PATH)
        state.fetchedAt = clock.millis()
        if (file == null) {
            state.etag = null
            if (state.list.value.albums.isNotEmpty()) push(account, state)
            return
        }
        // A file this app cannot read is left alone rather than overwritten.
        val theirs = SmartAlbumList.decode(file.data.decodeToString()) ?: return
        state.etag = file.etag
        val merged = state.list.value.merged(theirs, now())
        if (merged != state.list.value) {
            state.list.value = merged
            saveLocally(account.id, merged)
        }
        if (merged != theirs) push(account, state)
    }

    private suspend fun push(account: Account, state: State) {
        repeat(ATTEMPTS) {
            try {
                state.etag = files.write(
                    credentials.credentials(account),
                    SmartAlbumList.PATH,
                    state.list.value.encode().toByteArray(),
                    ifMatch = state.etag,
                )
                return
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                val file = files.read(credentials.credentials(account), SmartAlbumList.PATH)
                state.etag = file?.etag
                val theirs = file?.let { SmartAlbumList.decode(it.data.decodeToString()) ?: return }
                theirs?.let { state.list.value = state.list.value.merged(it, now()) }
                saveLocally(account.id, state.list.value)
            }
        }
    }

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Could not $what the smart albums", e)
        }
    }

    private fun now() = clock.millis() / MILLIS

    private suspend fun state(account: AccountId): State = states[account] ?: withContext(Dispatchers.IO) {
        val list = runCatching { file(account).readText() }.getOrNull()?.let(SmartAlbumList::decode) ?: SmartAlbumList()
        states.getOrPut(account) { State(list) }
    }

    private suspend fun saveLocally(account: AccountId, list: SmartAlbumList) = withContext(Dispatchers.IO) {
        runCatching {
            val file = file(account)
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(list.encode())
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the smart albums", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    companion object {
        /** As iOS: the file is read at most every 5 minutes unless forced. */
        const val REFRESH_INTERVAL_MS = 5 * 60 * 1000L
        private const val FILE_NAME = "smart-albums.json"
        private const val ATTEMPTS = 3
        private const val HTTP_PRECONDITION_FAILED = 412
        private const val MILLIS = 1000.0
        private const val TAG = "SmartAlbums"
    }
}
