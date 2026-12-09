/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The command palette's recently chosen entries of each account, newest first (as iOS `palette-recents.json`): their
 * ids, at most [CommandPalette.RECENT_LIMIT], kept in the account's folder on the device.
 */
@Singleton
class PaletteRecentStore @Inject constructor(private val storage: AccountStorage) {
    private val states = ConcurrentHashMap<AccountId, MutableStateFlow<List<String>>>()
    private val lock = Mutex()

    fun recents(account: AccountId): Flow<List<String>> = flow { emitAll(state(account)) }

    /** Puts an entry on top. */
    suspend fun remember(account: AccountId, id: String) {
        val state = state(account)
        lock.withLock {
            state.update { CommandPalette.remembering(id, it) }
            save(account, state.value)
        }
    }

    private suspend fun state(account: AccountId): MutableStateFlow<List<String>> =
        states[account] ?: withContext(Dispatchers.IO) {
            val ids = runCatching { file(account).takeIf { it.exists() }?.readText() }.getOrNull()?.let(::decode)
            states.getOrPut(account) { MutableStateFlow(ids.orEmpty().take(CommandPalette.RECENT_LIMIT)) }
        }

    private fun decode(text: String): List<String>? = try {
        Json.decodeFromString<List<String>>(text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun save(account: AccountId, ids: List<String>) = withContext(Dispatchers.IO) {
        runCatching {
            val file = file(account)
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(Json.encodeToString(ids))
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the palette's recent entries", it) }
    }

    private fun file(account: AccountId) = File(storage.filesDir(account), FILE_NAME)

    private companion object {
        const val FILE_NAME = "palette-recents.json"
        const val TAG = "CommandPalette"
    }
}
