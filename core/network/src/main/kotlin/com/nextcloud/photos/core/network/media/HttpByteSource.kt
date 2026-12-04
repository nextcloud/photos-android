/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.media

import com.nextcloud.photos.core.domain.media.ByteSource
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * A file on the server read in blocks with HTTP range requests (WebDAV GET with `Range`, SPEC §5.4), for reading video
 * and motion photo headers without downloading the file. The last few blocks are kept, so walking the headers of a
 * file costs one or two requests.
 *
 * Plain OkHttp on the account's client (trusted certificates, SSO), like the video player; it moves to android-library
 * together with the other media requests (SPEC §15) once there is an API for ranges there.
 */
class HttpByteSource(
    private val client: OkHttpClient,
    private val url: String,
    override val size: Long,
    private val blockSize: Int = DEFAULT_BLOCK,
) : ByteSource {
    private val blocks = object : LinkedHashMap<Long, ByteArray>(MAX_BLOCKS, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = this.size > MAX_BLOCKS
    }

    /** Requests sent so far. */
    var requests: Int = 0
        private set

    override suspend fun read(position: Long, length: Int): ByteArray {
        val end = minOf(size, position + length)
        if (position < 0 || end <= position) return ByteArray(0)
        val result = ByteArray((end - position).toInt())
        var at = position
        while (at < end) {
            val index = at / blockSize
            val block = block(index)
            val offset = (at - index * blockSize).toInt()
            val count = minOf(block.size - offset, (end - at).toInt())
            if (count <= 0) break
            System.arraycopy(block, offset, result, (at - position).toInt(), count)
            at += count
        }
        return if (at == end) result else result.copyOf((at - position).toInt())
    }

    private suspend fun block(index: Long): ByteArray = blocks[index] ?: fetch(index).also { blocks[index] = it }

    private suspend fun fetch(index: Long): ByteArray = withContext(Dispatchers.IO) {
        val start = index * blockSize
        val last = minOf(size, start + blockSize) - 1
        val request = Request.Builder().url(url).header("Range", "bytes=$start-$last").build()
        requests++
        client.newCall(request).execute().use { response ->
            when (response.code) {
                HTTP_PARTIAL -> response.body.bytes()

                // A server that ignores ranges: only the start of the file is worth reading from the full answer.
                HTTP_OK -> if (start == 0L) {
                    response.body.source().let { body ->
                        body.request(last + 1)
                        body.buffer.readByteArray(minOf(body.buffer.size, last + 1))
                    }
                } else {
                    throw IOException("The server does not support range requests")
                }

                else -> throw NetworkException(
                    NetworkFailure.OTHER,
                    "range: HTTP ${response.code}",
                    httpStatus = response.code,
                )
            }
        }
    }

    private companion object {
        const val DEFAULT_BLOCK = 64 * 1024
        const val MAX_BLOCKS = 4
        const val LOAD_FACTOR = 0.75f
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
    }
}
