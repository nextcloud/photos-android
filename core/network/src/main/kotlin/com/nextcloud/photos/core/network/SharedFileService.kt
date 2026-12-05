/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.GetFileContentRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.PutFileRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/** A small file's content and the ETag of that version (without quotes; null when the server sent none). */
class SharedFile(val data: ByteArray, val etag: String?)

/**
 * Small JSON files the app shares with the iOS app in the user's files (SPEC §11, `/.nextcloud-photos/…`), changed by
 * read-modify-write with ETags so that another device's change is never overwritten (android-library#2233).
 */
interface SharedFileService {
    /** The file at [path] (below the user's files root), or null when there is none. */
    suspend fun read(credentials: ClientCredentials, path: String): SharedFile?

    /**
     * Writes [data] to [path]: over the version [ifMatch] only, or with [ifMatch] null only when there is no file yet
     * (missing folders are made). Fails with 412 when the file changed (or appeared) meanwhile; returns the new ETag.
     */
    suspend fun write(credentials: ClientCredentials, path: String, data: ByteArray, ifMatch: String?): String?
}

@Singleton
class LibrarySharedFileService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : SharedFileService {

    override suspend fun read(credentials: ClientCredentials, path: String): SharedFile? = certificates.retrying {
        withContext(Dispatchers.IO) {
            val result = GetFileContentRemoteOperation(path).execute(clients.nextcloudClient(credentials))
            when {
                result.isSuccess -> result.resultData?.let { SharedFile(it.data, it.etag) }
                result.httpCode == HTTP_NOT_FOUND -> null
                else -> throw result.toNetworkException()
            }
        }
    }

    override suspend fun write(credentials: ClientCredentials, path: String, data: ByteArray, ifMatch: String?) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val body = data.toRequestBody(JSON)
                // Without ifMatch the operation sends If-None-Match: *, so a file made meanwhile is not replaced.
                val result = PutFileRemoteOperation(path, body, ifMatch = ifMatch)
                    .execute(clients.nextcloudClient(credentials))
                if (!result.isSuccess) throw result.toNetworkException()
                result.resultData?.etag
            }
        }

    private companion object {
        const val HTTP_NOT_FOUND = 404
        val JSON = "application/json".toMediaType()
    }
}
