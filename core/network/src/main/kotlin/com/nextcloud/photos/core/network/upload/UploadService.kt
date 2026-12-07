/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.upload

import com.nextcloud.photos.core.network.ClientCredentials
import java.io.InputStream

/** The bytes of a file to upload; [open] is called once per request, from the given offset. */
interface UploadContent {
    val length: Long

    fun open(offset: Long): InputStream
}

/** What the server reported about an uploaded file. */
data class UploadedFile(val fileId: Long?, val etag: String?)

/**
 * Uploads files (SPEC §7.17): one PUT for small files, Nextcloud's chunked upload v2 for large ones, in steps the
 * caller stores so an upload resumes after the process died. On android-library's NextcloudClient
 * (android-library#2231), so SSO accounts work too. Failures throw [com.nextcloud.photos.core.network.NetworkException]
 * with the HTTP status (412: the name is taken).
 *
 * Times are epoch seconds: [modifiedAt] is sent as `X-OC-MTime`, `createdAt` as `X-OC-CTime` (the Files app sends
 * both, and its conflict check compares both with the device file, SPEC §7.18.4).
 *
 * [onProgress] gets the bytes of this request sent so far. A request stops with an IOException when the calling
 * coroutine is cancelled.
 */
interface UploadService {
    /** Uploads [content] to [remotePath] in one request; never overwrites (412 when the file exists). */
    @Suppress("LongParameterList")
    suspend fun put(
        credentials: ClientCredentials,
        remotePath: String,
        content: UploadContent,
        modifiedAt: Long?,
        createdAt: Long?,
        onProgress: (Long) -> Unit,
    ): UploadedFile

    /** Creates [path] and its missing parents; an existing folder is fine. */
    suspend fun createFolder(credentials: ClientCredentials, path: String)

    /** Creates the chunked upload folder [uploadId] for [remotePath]; an existing one is fine. */
    suspend fun startChunked(credentials: ClientCredentials, uploadId: String, remotePath: String)

    /** The chunks the server has (number to size), or null when the upload folder is gone (expired). */
    suspend fun uploadedChunks(credentials: ClientCredentials, uploadId: String): Map<Int, Long>?

    @Suppress("LongParameterList")
    suspend fun putChunk(
        credentials: ClientCredentials,
        uploadId: String,
        number: Int,
        content: UploadContent,
        offset: Long,
        length: Long,
        remotePath: String,
        onProgress: (Long) -> Unit,
    )

    /** Assembles the chunks at [remotePath]; never overwrites (412 when the file exists, the chunks stay). */
    @Suppress("LongParameterList")
    suspend fun assemble(
        credentials: ClientCredentials,
        uploadId: String,
        remotePath: String,
        totalLength: Long,
        modifiedAt: Long?,
        createdAt: Long? = modifiedAt,
    ): UploadedFile

    /** Removes the chunked upload folder (cancel); a missing one is fine. */
    suspend fun cancelChunked(credentials: ClientCredentials, uploadId: String)
}
