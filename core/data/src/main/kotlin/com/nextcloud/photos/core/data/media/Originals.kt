/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.domain.offline.CacheTrim
import com.nextcloud.photos.core.domain.offline.CachedFile
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Original files, downloaded on demand for share, export, the viewer's "Show original" and later edit (SPEC §5.4),
 * into the account's cache folder as <fileId>-<etag>.<ext>, so a changed file is downloaded again. The cache keeps at
 * most [LIMIT_BYTES] (as iOS §5.5.2, least recently used first). An original kept offline (SPEC §7.19) is used
 * instead of downloading. Removed with the account (AccountStorage).
 */
@Singleton
class Originals @Inject constructor(
    private val http: AccountHttp,
    private val storage: AccountStorage,
    private val offline: OfflineStore,
) {

    /** The original of [item], kept offline, from the cache or downloaded; [onProgress] gets 0..1 while downloading. */
    suspend fun get(account: Account, item: MediaItem, onProgress: (Float) -> Unit = {}): File {
        offline.copy(account.id, item.fileId)
            ?.takeIf { it.quality == OfflineQuality.ORIGINALS && it.etag == item.etag }
            ?.let { return it.file }
        return withContext(Dispatchers.IO) {
            val dir = directory(account.id).apply { mkdirs() }
            val extension = item.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
            val file = File(dir, "${item.fileId}-${item.etag.filter(Char::isLetterOrDigit)}$extension")
            if (file.exists() && file.length() == item.size) {
                file.setLastModified(System.currentTimeMillis())
                return@withContext file
            }
            dir.listFiles { f -> f.name.startsWith("${item.fileId}-") }?.forEach { it.delete() }
            val partial = File(dir, file.name + PARTIAL)
            download(account, item, partial, onProgress)
            if (!partial.renameTo(file)) throw IOException("Could not store the original")
            trim(dir, keep = file.name)
            file
        }
    }

    /** Bytes the cache of [account] takes (Settings › Storage). */
    suspend fun cacheBytes(account: AccountId): Long = withContext(Dispatchers.IO) {
        directory(account).listFiles()?.sumOf { it.length() } ?: 0L
    }

    /** "Clear cache": the cached originals of [account]; originals kept offline stay. */
    suspend fun clear(account: AccountId) {
        withContext(Dispatchers.IO) { directory(account).deleteRecursively() }
    }

    private fun directory(account: AccountId) = File(storage.cacheDir(account), DIRECTORY)

    /** Least recently used originals go once the cache is over its limit; [keep] is the one just asked for. */
    private fun trim(dir: File, keep: String, limit: Long = LIMIT_BYTES) {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(PARTIAL) }.orEmpty()
        val cached = files.map { CachedFile(it.name, it.length(), it.lastModified()) }
        CacheTrim.evictions(cached, limit, keep = setOf(keep)).forEach { File(dir, it).delete() }
    }

    private suspend fun download(account: Account, item: MediaItem, target: File, onProgress: (Float) -> Unit) {
        val request = Request.Builder().url(http.davUrl(account, item.path)).build()
        http.client(account).newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw NetworkException(
                    NetworkFailure.OTHER,
                    "original: HTTP ${response.code}",
                    httpStatus = response.code,
                )
            }
            val total = response.body.contentLength().takeIf { it > 0 } ?: item.size
            response.body.byteStream().use { input ->
                target.outputStream().use { output -> copy(input, output, total, onProgress) }
            }
        }
    }

    private fun copy(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        total: Long,
        onProgress: (Float) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER)
        var done = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
            done += read
            if (total > 0) onProgress(done.toFloat() / total)
        }
    }

    companion object {
        /** As iOS §5.5.2: the originals cache has its own cap of 1 GB per account. */
        const val LIMIT_BYTES = 1_000_000_000L
        private const val DIRECTORY = "originals"
        private const val PARTIAL = ".part"
        private const val BUFFER = 64 * 1024
    }
}
