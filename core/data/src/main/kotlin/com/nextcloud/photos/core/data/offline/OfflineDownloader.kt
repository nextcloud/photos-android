/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.offline

import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

/** A file to keep offline, as the index knows it. */
data class OfflineTarget(val fileId: Long, val path: String, val name: String, val etag: String)

/** Downloads one file for offline use into a file (SPEC §7.19). */
fun interface OfflineDownloader {
    /**
     * Writes [target]'s original or its 4096 px preview to [into].
     * @throws NetworkException for server answers (with the HTTP status) and connection problems (UNREACHABLE)
     */
    suspend fun download(account: Account, target: OfflineTarget, quality: OfflineQuality, into: File)
}

/**
 * Over the account's HTTP client (SSO accounts through the Files app): originals with GET on WebDAV, previews from the
 * Photos app's endpoint (also for photos in albums shared by others), from the core endpoint where Photos has none.
 */
class HttpOfflineDownloader @Inject constructor(private val http: AccountHttp) : OfflineDownloader {
    override suspend fun download(account: Account, target: OfflineTarget, quality: OfflineQuality, into: File) {
        when (quality) {
            OfflineQuality.ORIGINALS -> get(account, http.davUrl(account, target.path), into)

            OfflineQuality.LARGE_PREVIEWS -> try {
                get(account, http.previewUrl(account, target.fileId, PREVIEW_SIZE), into)
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_NOT_FOUND) throw e
                get(account, http.corePreviewUrl(account, target.fileId, PREVIEW_SIZE), into)
            }
        }
    }

    private suspend fun get(account: Account, url: String, into: File) {
        val client = http.client(account)
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).build()
            try {
                client.newCall(request).execute().use {
                    if (!it.isSuccessful) {
                        throw NetworkException(NetworkFailure.OTHER, "offline: HTTP ${it.code}", httpStatus = it.code)
                    }
                    it.body.byteStream().use { input ->
                        into.outputStream().use { output -> copy(input, output) }
                    }
                }
            } catch (e: IOException) {
                // No connection, or cut off while reading.
                into.delete()
                throw NetworkException(NetworkFailure.UNREACHABLE, "offline download", e)
            }
        }
    }

    private suspend fun copy(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
        }
    }

    private companion object {
        const val PREVIEW_SIZE = 4096
        const val HTTP_NOT_FOUND = 404
        const val BUFFER = 64 * 1024
    }
}
