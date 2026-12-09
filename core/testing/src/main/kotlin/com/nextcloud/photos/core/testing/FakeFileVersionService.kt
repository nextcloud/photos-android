/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileVersion
import com.nextcloud.photos.core.network.FileVersionService
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure

/**
 * File versions in memory, newest first, by file id. [available] false answers as a server without the Versions app
 * (405); [keepsLabels] false accepts a name but does not keep it.
 */
class FakeFileVersionService : FileVersionService {
    val versions = mutableMapOf<Long, MutableList<FileVersion>>()
    val restored = mutableListOf<Pair<Long, String>>()
    var available = true
    var keepsLabels = true

    override suspend fun versions(credentials: ClientCredentials, fileId: Long): List<FileVersion> {
        if (!available) throw NetworkException(NetworkFailure.OTHER, "HTTP 405", httpStatus = HTTP_NOT_ALLOWED)
        return versions[fileId].orEmpty().toList()
    }

    override suspend fun setLabel(credentials: ClientCredentials, fileId: Long, versionId: String, label: String) {
        if (!keepsLabels) return
        val list = versions[fileId] ?: return
        val index = list.indexOfFirst { it.id == versionId }
        if (index >= 0) list[index] = list[index].copy(label = label)
    }

    override suspend fun restore(credentials: ClientCredentials, fileId: Long, versionId: String) {
        restored += fileId to versionId
    }

    private companion object {
        const val HTTP_NOT_ALLOWED = 405
    }
}
