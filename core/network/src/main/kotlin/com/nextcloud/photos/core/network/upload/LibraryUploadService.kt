/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.upload

import com.nextcloud.android.lib.resources.files.CreateFolderRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.AssembleChunkedUploadRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.CreateChunkedUploadRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.DeleteChunkedUploadRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.GetUploadedChunksRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.PutChunkRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.PutFileRemoteOperation
import com.nextcloud.common.NextcloudClient
import com.nextcloud.common.SessionTimeOut
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.nextcloud.photos.core.network.toNetworkException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import com.nextcloud.android.lib.resources.files.upload.UploadedFile as LibraryUploadedFile

@Singleton
class LibraryUploadService @Inject constructor(private val clients: NextcloudClientFactory) : UploadService {

    /** Upload clients wait long for the server (assembling a large file), and have no overall call timeout. */
    private val cache = ConcurrentHashMap<ClientCredentials, NextcloudClient>()

    private fun client(credentials: ClientCredentials): NextcloudClient = cache.getOrPut(credentials) {
        clients.nextcloudClient(credentials).withSessionTimeOut(SessionTimeOut(READ_TIMEOUT_MS, CONNECT_TIMEOUT_MS))
    }

    override suspend fun put(
        credentials: ClientCredentials,
        remotePath: String,
        content: UploadContent,
        modifiedAt: Long?,
        createdAt: Long?,
        onProgress: (Long) -> Unit,
    ): UploadedFile {
        val body = ContentRequestBody(content, 0, content.length, currentCoroutineContext()[Job], onProgress)
        return io { PutFileRemoteOperation(remotePath, body, modifiedAt, createdAt).execute(client(credentials)) }
            .dataOrThrow().toUploadedFile()
    }

    override suspend fun createFolder(credentials: ClientCredentials, path: String) {
        io { CreateFolderRemoteOperation(path, true).execute(client(credentials)) }.orThrow()
    }

    override suspend fun startChunked(credentials: ClientCredentials, uploadId: String, remotePath: String) {
        io { CreateChunkedUploadRemoteOperation(uploadId, remotePath).execute(client(credentials)) }.orThrow()
    }

    override suspend fun uploadedChunks(credentials: ClientCredentials, uploadId: String): Map<Int, Long>? {
        val result = io { GetUploadedChunksRemoteOperation(uploadId).execute(client(credentials)) }
        if (!result.isSuccess && result.httpCode == HttpURLConnection.HTTP_NOT_FOUND) return null
        return result.dataOrThrow().associate { it.number to it.size }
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
        val body = ContentRequestBody(content, offset, length, currentCoroutineContext()[Job], onProgress)
        io {
            PutChunkRemoteOperation(uploadId, number, body, remotePath, content.length).execute(client(credentials))
        }.orThrow()
    }

    override suspend fun assemble(
        credentials: ClientCredentials,
        uploadId: String,
        remotePath: String,
        totalLength: Long,
        modifiedAt: Long?,
        createdAt: Long?,
    ): UploadedFile = io {
        AssembleChunkedUploadRemoteOperation(uploadId, remotePath, totalLength, modifiedAt, createdAt)
            .execute(client(credentials))
    }.dataOrThrow().toUploadedFile()

    override suspend fun cancelChunked(credentials: ClientCredentials, uploadId: String) {
        io { DeleteChunkedUploadRemoteOperation(uploadId).execute(client(credentials)) }.orThrow()
    }

    private suspend fun <T> io(block: () -> RemoteOperationResult<T>): RemoteOperationResult<T> =
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            block()
        }

    private fun RemoteOperationResult<*>.orThrow() {
        if (!isSuccess) throw toNetworkException()
    }

    private fun LibraryUploadedFile.toUploadedFile() = UploadedFile(fileId, etag)

    private companion object {
        const val READ_TIMEOUT_MS = 30 * 60 * 1000
        const val CONNECT_TIMEOUT_MS = 30 * 1000
    }
}
