/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.network.PhotosConfigService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The album list's order (AL-1) and the order of an album's photos (AL-2). Where the server has the Photos user
 * settings `albumsSortOrder` and `albumPhotosSortOrder` (Photos with the extended API), they are the web app's and
 * changes are written there; elsewhere they are remembered on the device (as iOS).
 */
@Singleton
class AlbumSortOrders @Inject constructor(
    private val settings: SettingsRepository,
    private val features: ServerFeaturesRepository,
    private val config: PhotosConfigService,
    private val credentials: AccountCredentialsProvider,
) {
    /** Values written to the server whose new settings were not read back yet, by account and setting. */
    private val pending = MutableStateFlow<Map<Pair<AccountId, Setting>, String>>(emptyMap())

    fun albums(account: AccountId): Flow<AlbumSortOrder> = order(account, Setting.ALBUMS) { server, local ->
        AlbumSortOrder.fromKey(server) ?: local.albumsSortOrder
    }

    fun photos(account: AccountId): Flow<AlbumPhotosSortOrder> = order(account, Setting.PHOTOS) { server, local ->
        AlbumPhotosSortOrder.fromKey(server) ?: local.albumPhotosSortOrder
    }

    suspend fun setAlbums(account: Account, order: AlbumSortOrder) {
        settings.setAlbumsSortOrder(order)
        writeToServer(account, Setting.ALBUMS, order.key)
    }

    suspend fun setPhotos(account: Account, order: AlbumPhotosSortOrder) {
        settings.setAlbumPhotosSortOrder(order)
        writeToServer(account, Setting.PHOTOS, order.key)
    }

    private fun <T> order(
        account: AccountId,
        setting: Setting,
        choose: (server: String?, local: AppSettings) -> T,
    ): Flow<T> = combine(settings.settings, features.observe(account), pending) { local, features, pending ->
        val server = features?.photos?.let(setting.value)
        choose(server?.let { pending[account to setting] ?: it }, local)
    }.distinctUntilChanged()

    private suspend fun writeToServer(account: Account, setting: Setting, value: String) {
        val stored = features.observeCurrent(account)?.photos?.let(setting.value) ?: return
        if (stored == value && (account.id to setting) !in pending.value) return
        pending.update { it + ((account.id to setting) to value) }
        try {
            config.setAlbumSortOrder(credentials.credentials(account), setting == Setting.PHOTOS, value)
            // Read back, so the stored settings are the server's again.
            features.refresh(account, force = true)
            pending.update { it - (account.id to setting) }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // Offline: the order shows here and is written with the next change.
            PhotosLog.w(TAG, "Could not store the album order on the server", e)
        }
    }

    private enum class Setting(val value: (PhotosConfig) -> String?) {
        ALBUMS({ it.albumsSortOrder }),
        PHOTOS({ it.albumPhotosSortOrder }),
    }

    private companion object {
        const val TAG = "AlbumSortOrders"
    }
}
