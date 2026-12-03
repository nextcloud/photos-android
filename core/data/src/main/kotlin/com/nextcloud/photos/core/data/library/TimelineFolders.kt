/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.PhotosConfigService
import javax.inject.Inject

/**
 * The timeline folders (TL-7): stored on the server like the web app does, so web and app show the same timeline.
 * Changing them re-reads the server's settings and re-indexes (folders that left are dropped from the index).
 */
class TimelineFolders @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val config: PhotosConfigService,
    private val features: ServerFeaturesRepository,
    private val sync: LibrarySync,
) {
    suspend fun subfolders(account: Account, path: String): List<String> =
        config.listFolders(credentials.credentials(account), path)

    suspend fun set(account: Account, folders: List<String>) {
        require(folders.isNotEmpty()) { "At least one timeline folder" }
        config.setSourceFolders(credentials.credentials(account), folders.distinct())
        features.refresh(account, force = true).getOrThrow()
        sync.sync(account, SyncReason.SYNC_NOW)
    }
}
