/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.database.uploads.UploadEntity
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.domain.upload.UploadNames
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

/** How one upload attempt ended. */
sealed interface UploadOutcome {
    data class Done(val remotePath: String, val fileId: Long?, val etag: String? = null) : UploadOutcome

    /** Failed for good: the user has to do something ("Try again", free space, log in). */
    data class Failed(val error: UploadError) : UploadOutcome

    /** A connection or server problem: try again later, with backoff. */
    data class Retry(val cause: Throwable) : UploadOutcome
}

/**
 * Uploads one file (SPEC §7.17, as iOS Uploader): one PUT up to 10 MB, above that Nextcloud's chunked upload v2, whose
 * upload id and chunk size are saved first, so a later attempt (after a lost connection or the process died) sends
 * only the chunks the server does not have. Never overwrites: a taken name is tried again as "name (2)", "name (3)", …
 */
class Uploader(private val service: UploadService, private val newUploadId: () -> String) {

    @Inject
    constructor(service: UploadService) : this(service, { "photos-" + UUID.randomUUID() })

    /**
     * @param save stores the changed row (upload id, name attempt) before the next request depends on it
     * @param onBytes bytes of the file the server has so far
     */
    suspend fun upload(
        item: UploadEntity,
        credentials: ClientCredentials,
        content: UploadContent,
        save: suspend (UploadEntity) -> Unit,
        onBytes: (Long) -> Unit,
    ): UploadOutcome = try {
        if (ChunkPlan.isChunked(item.size)) {
            chunked(item, credentials, content, save, onBytes)
        } else {
            single(item, credentials, content, save, onBytes)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        classify(e)
    }

    private suspend fun single(
        item: UploadEntity,
        credentials: ClientCredentials,
        content: UploadContent,
        save: suspend (UploadEntity) -> Unit,
        onBytes: (Long) -> Unit,
    ): UploadOutcome {
        var current = item
        while (true) {
            val path = pathOf(current)
            try {
                val file = service.put(credentials, path, content, item.modifiedAt.takeIf { it > 0 }, onBytes)
                return UploadOutcome.Done(path, file.fileId, file.etag)
            } catch (e: NetworkException) {
                if (!e.nameTaken() || current.attempt >= MAX_NAME_ATTEMPTS) throw e
                current = current.copy(attempt = current.attempt + 1)
                save(current)
                onBytes(0)
            }
        }
    }

    private suspend fun chunked(
        item: UploadEntity,
        credentials: ClientCredentials,
        content: UploadContent,
        save: suspend (UploadEntity) -> Unit,
        onBytes: (Long) -> Unit,
    ): UploadOutcome {
        var current = item
        // The chunks are sent for the original name; the name is chosen when they are assembled.
        val target = UploadNames.path(item.folder, item.name)
        val resumed = current.chunkUploadId?.let { service.uploadedChunks(credentials, it) }
        val uploadId: String
        val chunkSize: Long
        if (resumed == null) {
            service.createFolder(credentials, item.folder)
            uploadId = newUploadId()
            chunkSize = ChunkPlan.chunkSize(item.size)
            service.startChunked(credentials, uploadId, target)
            current = current.copy(chunkUploadId = uploadId, chunkSize = chunkSize, uploadedBytes = 0)
            save(current)
        } else {
            uploadId = requireNotNull(current.chunkUploadId)
            chunkSize = current.chunkSize ?: ChunkPlan.chunkSize(item.size)
        }
        val uploaded = resumed.orEmpty()
        var done = ChunkPlan.uploadedBytes(item.size, chunkSize, uploaded)
        onBytes(done)
        for (chunk in ChunkPlan.remaining(item.size, chunkSize, uploaded)) {
            val before = done
            service.putChunk(credentials, uploadId, chunk.number, content, chunk.offset, chunk.length, target) {
                onBytes(before + it)
            }
            done += chunk.length
        }
        return assemble(current, credentials, uploadId, save)
    }

    private suspend fun assemble(
        item: UploadEntity,
        credentials: ClientCredentials,
        uploadId: String,
        save: suspend (UploadEntity) -> Unit,
    ): UploadOutcome {
        var current = item
        var createdFolder = false
        while (true) {
            val path = pathOf(current)
            try {
                val modifiedAt = item.modifiedAt.takeIf { it > 0 }
                val file = service.assemble(credentials, uploadId, path, item.size, modifiedAt)
                return UploadOutcome.Done(path, file.fileId, file.etag)
            } catch (e: NetworkException) {
                when {
                    e.nameTaken() && current.attempt < MAX_NAME_ATTEMPTS -> {
                        current = current.copy(attempt = current.attempt + 1)
                        save(current)
                    }

                    // The folder was removed while the chunks were on their way.
                    e.httpStatus == HTTP_CONFLICT && !createdFolder -> {
                        createdFolder = true
                        service.createFolder(credentials, item.folder)
                    }

                    else -> throw e
                }
            }
        }
    }

    private fun pathOf(item: UploadEntity) =
        UploadNames.path(item.folder, UploadNames.candidate(item.name, item.attempt))

    private fun NetworkException.nameTaken() = httpStatus == HTTP_PRECONDITION_FAILED

    companion object {
        const val MAX_NAME_ATTEMPTS = 999
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_CONFLICT = 409
        private const val HTTP_PRECONDITION_FAILED = 412
        private const val HTTP_TOO_LARGE = 413
        private const val HTTP_UNSUPPORTED_TYPE = 415
        private const val HTTP_INSUFFICIENT_STORAGE = 507

        /** Which failures wait for the user and which are tried again (connection, server busy, maintenance). */
        fun classify(error: Throwable): UploadOutcome = when (error) {
            is SourceUnreadableException -> UploadOutcome.Failed(UploadError.SOURCE_UNREADABLE)

            is NetworkException -> when {
                error.failure == NetworkFailure.UNAUTHORIZED || error.httpStatus == HTTP_UNAUTHORIZED ->
                    UploadOutcome.Failed(UploadError.UNAUTHORIZED)

                error.httpStatus == HTTP_INSUFFICIENT_STORAGE -> UploadOutcome.Failed(UploadError.QUOTA)

                error.httpStatus in setOf(HTTP_BAD_REQUEST, HTTP_FORBIDDEN, HTTP_TOO_LARGE, HTTP_UNSUPPORTED_TYPE) ->
                    UploadOutcome.Failed(UploadError.REJECTED)

                else -> UploadOutcome.Retry(error)
            }

            is IOException -> UploadOutcome.Retry(error)

            else -> UploadOutcome.Retry(error)
        }
    }
}

/** The file on the device cannot be read (deleted, permission taken back). */
class SourceUnreadableException(message: String, cause: Throwable? = null) : IOException(message, cause)
