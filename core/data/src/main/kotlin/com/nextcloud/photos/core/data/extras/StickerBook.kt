/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.extras

import android.content.Context
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A sticker made in the app (as iOS `Sticker`): a PNG file next to the book's list. */
@Serializable
data class Sticker(
    val id: String,
    /** Epoch milliseconds. */
    val createdAt: Long,
    val sourceFileId: Long? = null,
    /** The person's name for a sticker of a person's pack. */
    val pack: String? = null,
    val style: String,
    val width: Int,
    val height: Int,
) {
    val fileName: String get() = "$id.png"
}

/**
 * The sticker book (SPEC §8, as iOS §15.8.2 `StickerBook`): the stickers made in the app, per account, on this device
 * (PNG files and a JSON list in the account's folder; removed with the account). Not uploaded.
 */
@Singleton
class StickerBook @Inject constructor(@param:ApplicationContext private val context: Context) : AccountCleanup {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val books = HashMap<AccountId, MutableStateFlow<List<Sticker>>>()

    fun folder(account: AccountId): File = File(context.filesDir, "accounts/${account.value.hashCode()}/stickers")

    fun file(account: AccountId, sticker: Sticker): File = File(folder(account), sticker.fileName)

    /** The account's stickers, newest first. */
    suspend fun stickers(account: AccountId): StateFlow<List<Sticker>> = mutex.withLock { book(account) }.asStateFlow()

    private suspend fun book(account: AccountId): MutableStateFlow<List<Sticker>> = books.getOrPut(account) {
        MutableStateFlow(withContext(Dispatchers.IO) { load(account) })
    }

    private fun load(account: AccountId): List<Sticker> {
        val list = File(folder(account), LIST)
        if (!list.exists()) return emptyList()
        val stickers = runCatching { json.decodeFromString<List<Sticker>>(list.readText()) }.getOrDefault(emptyList())
        return stickers.filter { file(account, it).exists() }
    }

    /** Adds a sticker ([png], [width] × [height]) at the top of the book. */
    @Suppress("LongParameterList") // what the book keeps of a sticker
    suspend fun add(
        account: AccountId,
        png: ByteArray,
        width: Int,
        height: Int,
        source: Long?,
        pack: String?,
        style: String,
        now: Long,
    ): Sticker = mutex.withLock {
        val book = book(account)
        val sticker = Sticker(UUID.randomUUID().toString().uppercase(), now, source, pack, style, width, height)
        withContext(Dispatchers.IO) {
            folder(account).mkdirs()
            file(account, sticker).writeBytes(png)
            save(account, listOf(sticker) + book.value)
        }
        book.value = listOf(sticker) + book.value
        sticker
    }

    suspend fun remove(account: AccountId, ids: Set<String>) = mutex.withLock {
        val book = book(account)
        val kept = book.value.filterNot { it.id in ids }
        withContext(Dispatchers.IO) {
            book.value.filter { it.id in ids }.forEach { file(account, it).delete() }
            save(account, kept)
        }
        book.value = kept
    }

    /** The people with a pack, in the order their stickers were made (newest first). */
    fun packs(stickers: List<Sticker>): List<String> = stickers.mapNotNull { it.pack }.distinct()

    private fun save(account: AccountId, stickers: List<Sticker>) {
        val target = File(folder(account), LIST)
        val temp = File(folder(account), "$LIST.tmp")
        temp.writeText(json.encodeToString(stickers))
        temp.renameTo(target)
    }

    override suspend fun cleanUp(accountId: AccountId) {
        mutex.withLock {
            withContext(Dispatchers.IO) { folder(accountId).deleteRecursively() }
            books.remove(accountId)
        }
    }

    private companion object {
        const val LIST = "stickers.json"
    }
}
