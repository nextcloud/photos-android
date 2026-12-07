/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import com.nextcloud.photos.core.network.upload.UploadedFile
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation

/**
 * The in-memory upload server of the runs, whose uploads [server] (duplicate protection's view of the server) sees
 * too, so the destination check after an upload finds them. [holdChunk] makes that chunk wait until the run is
 * cancelled (a pause, the process going away), after the chunks before it arrived.
 */
class LinkedUploads(val uploads: FakeUploadService, private val server: FakeBackupServer) :
    UploadService by uploads {
    var holdChunk: Int? = null
    val holding = CompletableDeferred<Unit>()

    override suspend fun put(
        credentials: ClientCredentials,
        remotePath: String,
        content: UploadContent,
        modifiedAt: Long?,
        createdAt: Long?,
        onProgress: (Long) -> Unit,
    ): UploadedFile = uploads.put(credentials, remotePath, content, modifiedAt, createdAt, onProgress).also {
        server.put(remotePath, content.length, modifiedAt ?: 0)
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
        if (number == holdChunk) {
            holding.complete(Unit)
            awaitCancellation()
        }
        uploads.putChunk(credentials, uploadId, number, content, offset, length, remotePath, onProgress)
    }

    override suspend fun assemble(
        credentials: ClientCredentials,
        uploadId: String,
        remotePath: String,
        totalLength: Long,
        modifiedAt: Long?,
        createdAt: Long?,
    ): UploadedFile = uploads.assemble(credentials, uploadId, remotePath, totalLength, modifiedAt, createdAt).also {
        server.put(remotePath, totalLength, modifiedAt ?: 0)
    }
}
