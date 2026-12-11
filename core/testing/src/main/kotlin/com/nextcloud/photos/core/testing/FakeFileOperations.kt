/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import java.io.File

/** Records calls; [failure] makes the next calls fail. */
class FakeFileOperations : FileOperations {
    val favorites = mutableListOf<Pair<String, Boolean>>()
    val deletes = mutableListOf<Pair<String, String?>>()
    val moves = mutableListOf<Pair<String, String>>()
    val copies = mutableListOf<Pair<String, String>>()

    /** Targets that exist: a move or copy there fails with 412 (no overwrite). */
    val taken = mutableSetOf<String>()
    val metadata = mutableListOf<MetadataCall>()
    val replaced = mutableListOf<Replaced>()
    val comments = mutableListOf<Pair<Long, String>>()
    var failure: NetworkException? = null

    /** The ETag [replace] answers. */
    var nextEtag: String = "new-etag"

    data class MetadataCall(
        val path: String,
        val serverTime: Long?,
        val latitude: Double?,
        val longitude: Double?,
        val removeLocation: Boolean,
    )

    /** What [replace] uploaded: the file's bytes, as the file is temporary. */
    class Replaced(val path: String, val bytes: ByteArray, val ifMatch: String, val modifiedAt: Long?)

    override suspend fun setFavorite(credentials: ClientCredentials, path: String, favorite: Boolean) {
        failure?.let { throw it }
        favorites += path to favorite
    }

    override suspend fun delete(credentials: ClientCredentials, path: String, etag: String?) {
        failure?.let { throw it }
        deletes += path to etag
    }

    override suspend fun move(credentials: ClientCredentials, source: String, target: String) {
        failure?.let { throw it }
        if (target in taken) throw NetworkException(NetworkFailure.OTHER, httpStatus = HTTP_PRECONDITION_FAILED)
        moves += source to target
    }

    /** Renames as source, target and the If-Match ETag. */
    val renames = mutableListOf<Triple<String, String, String?>>()

    /** ETags the server no longer has: a rename with one fails with 412. */
    val changedEtags = mutableSetOf<String>()

    override suspend fun rename(credentials: ClientCredentials, source: String, target: String, ifMatch: String?) {
        failure?.let { throw it }
        if (target in taken || ifMatch in changedEtags) {
            throw NetworkException(NetworkFailure.OTHER, httpStatus = HTTP_PRECONDITION_FAILED)
        }
        renames += Triple(source, target, ifMatch)
    }

    override suspend fun copy(credentials: ClientCredentials, source: String, target: String) {
        failure?.let { throw it }
        if (target in taken) throw NetworkException(NetworkFailure.OTHER, httpStatus = HTTP_PRECONDITION_FAILED)
        copies += source to target
    }

    override suspend fun setMetadata(
        credentials: ClientCredentials,
        path: String,
        serverTime: Long?,
        latitude: Double?,
        longitude: Double?,
        removeLocation: Boolean,
    ) {
        failure?.let { throw it }
        metadata += MetadataCall(path, serverTime, latitude, longitude, removeLocation)
    }

    override suspend fun replace(
        credentials: ClientCredentials,
        path: String,
        file: File,
        mimeType: String,
        ifMatch: String,
        modifiedAt: Long?,
    ): String? {
        failure?.let { throw it }
        replaced += Replaced(path, file.readBytes(), ifMatch, modifiedAt)
        return nextEtag
    }

    override suspend fun comment(credentials: ClientCredentials, fileId: Long, message: String) {
        failure?.let { throw it }
        comments += fileId to message
    }
}

private const val HTTP_PRECONDITION_FAILED = 412
