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
import com.nextcloud.photos.core.network.SharedFolder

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

    /** Folders' ETags change with every write and delete below them, as on Nextcloud; a file answers its own. */
    override suspend fun folderEtag(credentials: ClientCredentials, path: String): String? {
        failure?.let { throw it }
        calls += "etag $path"
        return files[path]?.etag ?: folderEtagOf(path)
    }

    override suspend fun list(credentials: ClientCredentials, path: String): SharedFolder? {
        failure?.let { throw it }
        calls += "list $path"
        val etag = folderEtagOf(path) ?: return null
        val prefix = "${path.trimEnd('/')}/"
        val children = files.filterKeys { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
        return SharedFolder(etag, children.entries.associate { (key, file) -> key.removePrefix(prefix) to file.etag })
    }

    override suspend fun delete(credentials: ClientCredentials, path: String, ifMatch: String?) {
        failure?.let { throw it }
        calls += "delete $path ${ifMatch ?: "any"}"
        beforeWrite(path)
        val current = files[path] ?: return
        if (ifMatch != null && current.etag != ifMatch) {
            throw NetworkException(NetworkFailure.OTHER, "HTTP 412", httpStatus = HTTP_PRECONDITION_FAILED)
        }
        files.remove(path)
        version++
    }

    /** Removes a file as another device would. */
    fun remove(path: String) {
        files.remove(path)
        version++
    }

    private fun folderEtagOf(path: String): String? {
        val prefix = "${path.trimEnd('/')}/"
        if (files.keys.none { it.startsWith(prefix) } && path !in folders) return null
        return "folder-$version"
    }

    /** Folders that exist although they are empty. */
    val folders = mutableSetOf<String>()

    private companion object {
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
