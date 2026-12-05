/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.offline.OfflineDownloader
import com.nextcloud.photos.core.data.offline.OfflineScheduler
import com.nextcloud.photos.core.data.offline.OfflineTarget
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.network.NetworkException
import java.io.File

/** Records which accounts got an offline pass scheduled. */
class FakeOfflineScheduler : OfflineScheduler {
    val scheduled = mutableListOf<AccountId>()

    override fun schedule(account: AccountId) {
        scheduled += account
    }

    override suspend fun librarySynced(account: AccountId) {
        scheduled += account
    }
}

/**
 * Writes "<fileId>:<etag>:<quality>" for each download, so tests can tell versions and qualities apart; [failures]
 * makes the downloads of files fail.
 */
class FakeOfflineDownloader : OfflineDownloader {
    val downloads = mutableListOf<Pair<Long, OfflineQuality>>()
    val failures = mutableMapOf<Long, NetworkException>()

    override suspend fun download(account: Account, target: OfflineTarget, quality: OfflineQuality, into: File) {
        failures[target.fileId]?.let { throw it }
        downloads += target.fileId to quality
        into.writeText("${target.fileId}:${target.etag}:$quality")
    }
}
