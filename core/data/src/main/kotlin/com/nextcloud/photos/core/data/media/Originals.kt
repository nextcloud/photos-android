/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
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
 * Original files, downloaded on demand for share, export and later edit (SPEC §5.4), into the account's cache folder
 * as <fileId>-<etag>.<ext>, so a changed file is downloaded again. Removed with the account (AccountStorage).
 */
@Singleton
class Originals @Inject constructor(private val http: AccountHttp, private val storage: AccountStorage) {

    /** The original of [item], from the cache or downloaded; [onProgress] gets 0..1 while downloading. */
    suspend fun get(account: Account, item: MediaItem, onProgress: (Float) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val dir = File(storage.cacheDir(account.id), DIRECTORY).apply { mkdirs() }
            val extension = item.name.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty()
            val file = File(dir, "${item.fileId}-${item.etag.filter(Char::isLetterOrDigit)}$extension")
            if (file.exists() && file.length() == item.size) return@withContext file
            dir.listFiles { f -> f.name.startsWith("${item.fileId}-") }?.forEach { it.delete() }
            val partial = File(dir, file.name + PARTIAL)
            download(account, item, partial, onProgress)
            if (!partial.renameTo(file)) throw IOException("Could not store the original")
            file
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

    private companion object {
        const val DIRECTORY = "originals"
        const val PARTIAL = ".part"
        const val BUFFER = 64 * 1024
    }
}
