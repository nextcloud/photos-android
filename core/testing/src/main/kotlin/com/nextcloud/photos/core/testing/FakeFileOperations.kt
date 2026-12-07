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

/** Records calls; [failure] makes the next calls fail. */
class FakeFileOperations : FileOperations {
    val favorites = mutableListOf<Pair<String, Boolean>>()
    val deletes = mutableListOf<Pair<String, String?>>()
    val moves = mutableListOf<Pair<String, String>>()
    var failure: NetworkException? = null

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
        moves += source to target
    }
}
