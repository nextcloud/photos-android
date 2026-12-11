/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileIdLookupService
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure

/**
 * What the server says about file ids, set by each test (as iOS `FakeOrphanProbe`): [existing] files anywhere in the
 * user's files, [trashed] ones; [fails] fails every call; [asked] and [trashLooks] record the questions.
 */
class FakeFileIdLookupService : FileIdLookupService {
    var existing: Set<Long> = emptySet()
    var trashed: Set<Long> = emptySet()
    var fails = false
    val asked = mutableListOf<List<Long>>()
    var trashLooks = 0

    override suspend fun existing(credentials: ClientCredentials, fileIds: List<Long>): Set<Long> {
        if (fails) throw NetworkException(NetworkFailure.UNREACHABLE, "offline")
        asked += fileIds
        return existing.intersect(fileIds.toSet())
    }

    override suspend fun trashed(credentials: ClientCredentials): Set<Long> {
        if (fails) throw NetworkException(NetworkFailure.UNREACHABLE, "offline")
        trashLooks++
        return trashed
    }
}
