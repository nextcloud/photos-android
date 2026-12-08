/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.TrashService

/** A trash bin in memory: [items] is its content; [failure] makes the next calls fail. */
class FakeTrashService(var items: List<TrashedItem> = emptyList()) : TrashService {
    val restored = mutableListOf<String>()
    val deleted = mutableListOf<String>()
    var emptied = 0
    var failure: NetworkException? = null

    /** Names whose restore fails with [failure] even when it is null. */
    val failingRestores = mutableMapOf<String, NetworkException>()

    override suspend fun list(credentials: ClientCredentials, mimeTypes: Set<String>): List<TrashedItem> {
        failure?.let { throw it }
        return items.filter { it.mimeType in mimeTypes }.sortedByDescending { it.deletedAt ?: Long.MIN_VALUE }
    }

    override suspend fun restore(credentials: ClientCredentials, trashName: String) {
        failure?.let { throw it }
        failingRestores[trashName]?.let { throw it }
        restored += trashName
        items = items.filterNot { it.trashName == trashName }
    }

    override suspend fun deletePermanently(credentials: ClientCredentials, trashName: String) {
        failure?.let { throw it }
        deleted += trashName
        items = items.filterNot { it.trashName == trashName }
    }

    override suspend fun empty(credentials: ClientCredentials) {
        failure?.let { throw it }
        emptied++
        items = emptyList()
    }
}
