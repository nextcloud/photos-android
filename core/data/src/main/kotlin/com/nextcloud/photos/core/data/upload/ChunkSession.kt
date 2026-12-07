/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService

/** A chunked upload (v2) on the server: its upload folder and chunk size, stored so it can be resumed. */
data class ChunkSession(val uploadId: String, val chunkSize: Long)

/**
 * Sends the chunks of [content] for [target] (SPEC §7.17, §7.18.5): resumes [previous] with only the chunks the server
 * does not have whole, or, when there is none or the server dropped it (expired), starts a new upload folder and
 * stores it with [onStart] before the first chunk goes. Assembling is left to the caller, which chooses the name.
 *
 * @param folder the folder [target] goes into, created first for a new upload
 * @param onBytes bytes of the file the server has so far
 */
@Suppress("LongParameterList")
suspend fun UploadService.sendChunks(
    credentials: ClientCredentials,
    previous: ChunkSession?,
    folder: String,
    target: String,
    content: UploadContent,
    newUploadId: () -> String,
    onStart: suspend (ChunkSession) -> Unit,
    onBytes: (Long) -> Unit,
): ChunkSession {
    val size = content.length
    val resumed = previous?.let { uploadedChunks(credentials, it.uploadId) }
    val session = if (previous != null && resumed != null) {
        previous
    } else {
        createFolder(credentials, folder)
        ChunkSession(newUploadId(), ChunkPlan.chunkSize(size)).also {
            startChunked(credentials, it.uploadId, target)
            onStart(it)
        }
    }
    val uploaded = resumed.takeIf { session === previous }.orEmpty()
    var done = ChunkPlan.uploadedBytes(size, session.chunkSize, uploaded)
    onBytes(done)
    for (chunk in ChunkPlan.remaining(size, session.chunkSize, uploaded)) {
        val before = done
        putChunk(credentials, session.uploadId, chunk.number, content, chunk.offset, chunk.length, target) {
            onBytes(before + it)
        }
        done += chunk.length
    }
    return session
}
