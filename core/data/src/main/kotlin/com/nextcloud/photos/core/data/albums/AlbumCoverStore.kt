/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.domain.albums.AlbumLookBook
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.SharedFileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The album covers chosen in the app (AL-7), shared with the iOS app and the user's other devices through
 * `/.nextcloud-photos/album-covers.json` (SPEC §11, iOS §16.8.2 `AlbumLookStore`): a copy on the device is used at
 * once; the file is read when the albums are refreshed (at most every [REFRESH_INTERVAL_MS]) and written after a change
 * with `If-Match` (`If-None-Match: *` for the first version). On 412 the newer file is read, merged album by album (the
 * later choice wins) and written again. Changes made offline go up with the next read. Unknown fields are kept.
 * The chosen covers are copied into the albums' rows, so the cards and headers show them.
 */
@Singleton
class AlbumCoverStore @Inject constructor(
    private val storage: AccountStorage,
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val files: SharedFileService,
    private val clock: Clock,
) {
    private class State(var book: AlbumLookBook, var etag: String? = null, var fetchedAt: Long? = null) {
        val lock = Mutex()
    }

    private val states = ConcurrentHashMap<AccountId, State>()

    /** The choices on this device (read from the copy on the device the first time). */
    suspend fun book(account: AccountId): AlbumLookBook = state(account).book

    /**
     * Takes in what other devices chose; without [force] at most every [REFRESH_INTERVAL_MS]. Failures (offline, an
     * unreadable file) keep the choices on the device.
     */
    suspend fun refresh(account: Account, force: Boolean = false) {
        val state = state(account.id)
        state.lock.withLock {
            val last = state.fetchedAt
            if (!force && last != null && clock.millis() - last < REFRESH_INTERVAL_MS) return
            try {
                pull(account, state)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Could not read the album covers", e)
            }
        }
        apply(account.id)
    }

    /** [albumName] shows [cover] (null: its own cover again); kept on the device at once, then in the user's files. */
    suspend fun choose(account: Account, albumName: String, cover: Long?) = change(account) {
        it.choose(AlbumLookBook.ownKey(albumName), cover, clock.instant())
    }

    /** An album was renamed: its choice follows it on the device now, and in the user's files with the next refresh. */
    suspend fun renamed(account: AccountId, from: String, to: String) {
        val state = state(account)
        state.lock.withLock {
            if (state.book.albums[AlbumLookBook.ownKey(from)] == null) return
            state.book = state.book.rename(AlbumLookBook.ownKey(from), AlbumLookBook.ownKey(to), clock.instant())
            state.fetchedAt = null
            saveLocally(account, state.book)
        }
        apply(account)
    }

    /** Copies the chosen covers of own albums into the albums' rows (by name). */
    suspend fun apply(account: AccountId) {
        val book = state(account).book
        val db = databases.get(account)
        db.withTransaction {
            val dao = db.albumDao()
            dao.clearChosenCovers()
            book.albums.forEach { (key, _) ->
                if (!key.startsWith(OWN)) return@forEach
                book.look(key)?.cover?.let { dao.setChosenCover(key.removePrefix(OWN), it) }
            }
        }
    }

    private suspend fun change(account: Account, update: (AlbumLookBook) -> AlbumLookBook) {
        val state = state(account.id)
        state.lock.withLock {
            state.book = update(state.book)
            saveLocally(account.id, state.book)
        }
        apply(account.id)
        state.lock.withLock {
            try {
                push(account, state)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Offline or refused: the choice stays here and goes up with the next refresh.
                state.fetchedAt = null
                PhotosLog.w(TAG, "Could not save the album covers", e)
            }
        }
        apply(account.id)
    }

    private suspend fun pull(account: Account, state: State) {
        val file = files.read(credentials.credentials(account), AlbumLookBook.PATH)
        state.fetchedAt = clock.millis()
        if (file == null) {
            state.etag = null
            // No file yet: what was chosen here before (offline, or before the file existed) goes up.
            if (state.book.albums.isNotEmpty()) push(account, state)
            return
        }
        // A file this app cannot read (not JSON, another shape) is left alone rather than overwritten.
        val theirs = AlbumLookBook.decode(file.data.decodeToString()) ?: return
        state.etag = file.etag
        val merged = state.book.merged(theirs)
        if (merged != state.book) {
            state.book = merged
            saveLocally(account.id, merged)
        }
        if (merged != theirs) push(account, state)
    }

    /** Writes the book over the version last read; when another device wrote in between, merges and tries again. */
    private suspend fun push(account: Account, state: State) {
        repeat(ATTEMPTS) {
            try {
                state.etag = files.write(
                    credentials.credentials(account),
                    AlbumLookBook.PATH,
                    state.book.encode().toByteArray(),
                    ifMatch = state.etag,
                )
                return
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                val file = files.read(credentials.credentials(account), AlbumLookBook.PATH)
                state.etag = file?.etag
                val theirs = file?.let { AlbumLookBook.decode(it.data.decodeToString()) ?: return }
                theirs?.let { state.book = state.book.merged(it) }
                saveLocally(account.id, state.book)
            }
        }
    }

    private suspend fun state(account: AccountId): State = states[account] ?: withContext(Dispatchers.IO) {
        val book = runCatching { file(account).readText() }.getOrNull()?.let(AlbumLookBook::decode) ?: AlbumLookBook()
        states.getOrPut(account) { State(book) }
    }

    private suspend fun saveLocally(account: AccountId, book: AlbumLookBook) = withContext(Dispatchers.IO) {
        runCatching {
            val file = file(account)
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(book.encode())
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the album covers", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    companion object {
        /** As iOS: the file is read at most every 5 minutes unless forced. */
        const val REFRESH_INTERVAL_MS = 5 * 60 * 1000L
        private const val FILE_NAME = "album-covers.json"
        private const val OWN = "own:"
        private const val ATTEMPTS = 3
        private const val HTTP_PRECONDITION_FAILED = 412
        private const val TAG = "AlbumCovers"
    }
}
