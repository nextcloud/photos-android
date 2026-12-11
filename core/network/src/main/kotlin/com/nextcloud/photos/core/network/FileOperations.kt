/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.CopyRemoteOperation
import com.nextcloud.android.lib.resources.files.CreateFolderRemoteOperation
import com.nextcloud.android.lib.resources.files.DeleteFileRemoteOperation
import com.nextcloud.android.lib.resources.files.MoveRemoteOperation
import com.nextcloud.android.lib.resources.files.SetFavoriteRemoteOperation
import com.nextcloud.android.lib.resources.files.upload.PutFileRemoteOperation
import com.nextcloud.android.lib.resources.photos.SetPhotoMetadataRemoteOperation
import com.owncloud.android.lib.resources.comments.CommentFileRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Writes to files, on android-library's NextcloudClient so they also work for SSO accounts (android-library#2229). */
interface FileOperations {
    suspend fun setFavorite(credentials: ClientCredentials, path: String, favorite: Boolean)

    /** Moves the file to the server's trash bin; with [etag], only if the file did not change (If-Match). */
    suspend fun delete(credentials: ClientCredentials, path: String, etag: String?)

    /**
     * Moves the file at [source] to [target] without overwriting anything (`Overwrite: F`): a taken [target] fails
     * with 412. Missing parent folders of [target] are created (on a 409, then the move is tried again), as the web app
     * does when it archives (SPEC §7.13).
     */
    suspend fun move(credentials: ClientCredentials, source: String, target: String)

    /**
     * Renames the file at [source] to [target] in the same folder (SPEC §7.16 batch rename, as iOS `move(ifMatch:)`):
     * only while it still has the ETag [ifMatch] (else 412), never over another file (`Overwrite: F`, also 412).
     */
    suspend fun rename(credentials: ClientCredentials, source: String, target: String, ifMatch: String?)

    /**
     * Copies the file at [source] to [target] without overwriting anything (`Overwrite: F`): a taken [target] fails
     * with 412, a missing parent folder with 409 (android-library#2247).
     */
    suspend fun copy(credentials: ClientCredentials, source: String, target: String)

    /**
     * Changes when and where the photo at [path] was taken as server metadata (SPEC §7.16, Nextcloud 35+,
     * android-library#2243): [serverTime] (epoch seconds) and the position, or [removeLocation]; null leaves a value.
     * Older servers fail with 500, files the user may not change with 403.
     */
    @Suppress("LongParameterList")
    suspend fun setMetadata(
        credentials: ClientCredentials,
        path: String,
        serverTime: Long?,
        latitude: Double?,
        longitude: Double?,
        removeLocation: Boolean,
    )

    /**
     * Uploads [file] over the file at [path] while it still has the ETag [ifMatch] (else 412), keeping [modifiedAt]
     * (epoch seconds) as its modification time; the old content stays in the file's versions. Returns the new ETag.
     */
    suspend fun replace(
        credentials: ClientCredentials,
        path: String,
        file: File,
        mimeType: String,
        ifMatch: String,
        modifiedAt: Long?,
    ): String?

    /** Adds [message] as a comment of the user to the file [fileId] (the comments app; captions of imports). */
    suspend fun comment(credentials: ClientCredentials, fileId: Long, message: String)
}

@Singleton
class LibraryFileOperations @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : FileOperations {

    override suspend fun setFavorite(credentials: ClientCredentials, path: String, favorite: Boolean) {
        run { SetFavoriteRemoteOperation(path, favorite).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun delete(credentials: ClientCredentials, path: String, etag: String?) {
        run { DeleteFileRemoteOperation(path, etag).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun move(credentials: ClientCredentials, source: String, target: String) {
        val client = clients.nextcloudClient(credentials)
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val first = MoveRemoteOperation(source, target).execute(client)
                val result = if (first.httpCode == HTTP_CONFLICT) {
                    val parent = target.substringBeforeLast('/', "")

                    @Suppress("DEPRECATION")
                    val created = CreateFolderRemoteOperation(parent).execute(client)
                    if (!created.isSuccess) throw created.toNetworkException()
                    @Suppress("DEPRECATION")
                    MoveRemoteOperation(source, target).execute(client)
                } else {
                    first
                }
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
    }

    override suspend fun rename(credentials: ClientCredentials, source: String, target: String, ifMatch: String?) {
        run { MoveRemoteOperation(source, target, etag = ifMatch).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun copy(credentials: ClientCredentials, source: String, target: String) {
        run { CopyRemoteOperation(source, target).execute(clients.nextcloudClient(credentials)) }
    }

    override suspend fun setMetadata(
        credentials: ClientCredentials,
        path: String,
        serverTime: Long?,
        latitude: Double?,
        longitude: Double?,
        removeLocation: Boolean,
    ) {
        run {
            SetPhotoMetadataRemoteOperation(path, serverTime, latitude, longitude, removeLocation)
                .execute(clients.nextcloudClient(credentials))
        }
    }

    override suspend fun replace(
        credentials: ClientCredentials,
        path: String,
        file: File,
        mimeType: String,
        ifMatch: String,
        modifiedAt: Long?,
    ): String? = certificates.retrying {
        withContext(Dispatchers.IO) {
            val body = file.asRequestBody(mimeType.toMediaTypeOrNull())
            val result = PutFileRemoteOperation(path, body, modificationTime = modifiedAt, ifMatch = ifMatch)
                .execute(clients.nextcloudClient(credentials))
            if (!result.isSuccess) throw result.toNetworkException()
            result.resultData?.etag
        }
    }

    override suspend fun comment(credentials: ClientCredentials, fileId: Long, message: String) {
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val result = CommentFileRemoteOperation(message, fileId).execute(clients.nextcloudClient(credentials))
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
    }

    private suspend fun run(block: () -> com.owncloud.android.lib.common.operations.RemoteOperationResult<Unit>) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val result = block()
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
}

private const val HTTP_CONFLICT = 409
