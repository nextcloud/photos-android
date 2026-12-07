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
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import com.nextcloud.photos.core.network.upload.UploadedFile

/**
 * A server in memory: [files] by path, chunked uploads by id. Never overwrites (412), as the real one with the
 * app's headers. [failChunk] makes that chunk number fail once with a lost connection, [failure] fails every call.
 */
class FakeUploadService : UploadService {
    val files = mutableMapOf<String, ByteArray>()
    val folders = mutableSetOf("/")
    val chunkUploads = mutableMapOf<String, MutableMap<Int, ByteArray>>()
    val calls = mutableListOf<String>()
    val modifiedTimes = mutableMapOf<String, Long?>()
    val createdTimes = mutableMapOf<String, Long?>()
    var failChunk: Int? = null
    var failure: NetworkException? = null
    private var nextFileId = 100L

    override suspend fun put(
        credentials: ClientCredentials,
        remotePath: String,
        content: UploadContent,
        modifiedAt: Long?,
        createdAt: Long?,
        onProgress: (Long) -> Unit,
    ): UploadedFile {
        calls += "PUT $remotePath"
        failure?.let { throw it }
        if (remotePath in files) throw status(PRECONDITION_FAILED)
        val bytes = content.open(0).use { it.readBytes() }
        onProgress(bytes.size.toLong())
        return store(remotePath, bytes, modifiedAt, createdAt)
    }

    override suspend fun createFolder(credentials: ClientCredentials, path: String) {
        calls += "MKCOL $path"
        failure?.let { throw it }
        var current = ""
        path.split('/').filter { it.isNotEmpty() }.forEach {
            current += "/$it"
            folders += current
        }
    }

    override suspend fun startChunked(credentials: ClientCredentials, uploadId: String, remotePath: String) {
        calls += "START $uploadId"
        failure?.let { throw it }
        chunkUploads.getOrPut(uploadId) { mutableMapOf() }
    }

    override suspend fun uploadedChunks(credentials: ClientCredentials, uploadId: String): Map<Int, Long>? {
        calls += "LIST $uploadId"
        failure?.let { throw it }
        return chunkUploads[uploadId]?.mapValues { it.value.size.toLong() }
    }

    override suspend fun putChunk(
        credentials: ClientCredentials,
        uploadId: String,
        number: Int,
        content: UploadContent,
        offset: Long,
        length: Long,
        remotePath: String,
        onProgress: (Long) -> Unit,
    ) {
        calls += "CHUNK $number"
        failure?.let { throw it }
        val chunks = chunkUploads[uploadId] ?: throw status(NOT_FOUND)
        val bytes = content.open(offset).use { input -> ByteArray(length.toInt()).also { input.read(it) } }
        if (failChunk == number) {
            failChunk = null
            // Cut off half way: the server keeps what arrived.
            chunks[number] = bytes.copyOf(bytes.size / 2)
            throw NetworkException(NetworkFailure.UNREACHABLE, "connection lost")
        }
        chunks[number] = bytes
        onProgress(length)
    }

    override suspend fun assemble(
        credentials: ClientCredentials,
        uploadId: String,
        remotePath: String,
        totalLength: Long,
        modifiedAt: Long?,
        createdAt: Long?,
    ): UploadedFile {
        calls += "MOVE $remotePath"
        failure?.let { throw it }
        val chunks = chunkUploads[uploadId] ?: throw status(NOT_FOUND)
        if (remotePath in files) throw status(PRECONDITION_FAILED)
        if (remotePath.substringBeforeLast('/').ifEmpty { "/" } !in folders) throw status(CONFLICT)
        val bytes = chunks.toSortedMap().values.fold(ByteArray(0)) { all, chunk -> all + chunk }
        check(bytes.size.toLong() == totalLength) { "Assembled ${bytes.size} of $totalLength bytes" }
        chunkUploads.remove(uploadId)
        return store(remotePath, bytes, modifiedAt, createdAt)
    }

    override suspend fun cancelChunked(credentials: ClientCredentials, uploadId: String) {
        calls += "DELETE $uploadId"
        chunkUploads.remove(uploadId)
    }

    private fun store(path: String, bytes: ByteArray, modifiedAt: Long?, createdAt: Long?): UploadedFile {
        files[path] = bytes
        modifiedTimes[path] = modifiedAt
        createdTimes[path] = createdAt
        return UploadedFile(nextFileId++, "etag-$path")
    }

    private fun status(code: Int) = NetworkException(NetworkFailure.OTHER, "HTTP $code", httpStatus = code)

    companion object {
        const val NOT_FOUND = 404
        const val CONFLICT = 409
        const val PRECONDITION_FAILED = 412
    }
}
