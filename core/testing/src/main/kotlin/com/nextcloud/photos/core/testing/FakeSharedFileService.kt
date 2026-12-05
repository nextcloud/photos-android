/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.SharedFile
import com.nextcloud.photos.core.network.SharedFileService

/**
 * Files in memory with ETags, answering conditional writes as Nextcloud does: 412 when `If-Match` names another
 * version, or when there is a file and the write asked for none (`If-None-Match: *`). [failure] fails every call;
 * [beforeWrite] runs before a write is checked, for example to let "another device" write first.
 */
class FakeSharedFileService : SharedFileService {
    val files = mutableMapOf<String, SharedFile>()
    val calls = mutableListOf<String>()
    var failure: NetworkException? = null
    var beforeWrite: (path: String) -> Unit = {}
    private var version = 0

    /** Stores [text] as another device would, with a new ETag. */
    fun put(path: String, text: String): String {
        val etag = "v${++version}"
        files[path] = SharedFile(text.toByteArray(), etag)
        return etag
    }

    fun text(path: String): String? = files[path]?.data?.decodeToString()

    override suspend fun read(credentials: ClientCredentials, path: String): SharedFile? {
        failure?.let { throw it }
        calls += "read $path"
        return files[path]
    }

    override suspend fun write(
        credentials: ClientCredentials,
        path: String,
        data: ByteArray,
        ifMatch: String?,
    ): String {
        failure?.let { throw it }
        calls += "write $path ${ifMatch ?: "new"}"
        beforeWrite(path)
        val current = files[path]
        if (current?.etag != ifMatch) {
            throw NetworkException(NetworkFailure.OTHER, "HTTP 412", httpStatus = HTTP_PRECONDITION_FAILED)
        }
        return put(path, data.decodeToString())
    }

    private companion object {
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
