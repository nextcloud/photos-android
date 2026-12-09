/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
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
 * The server's daily On this day notification (ME-1, iOS §7.21: "writes server config `onThisDayNotifications` when
 * supported"): a setting of the user on the server, shared with the web app. Null where the server does not send it.
 */
@Singleton
class OnThisDayNotifications @Inject constructor(
    private val features: ServerFeaturesRepository,
    private val config: PhotosConfigService,
    private val credentials: AccountCredentialsProvider,
) {
    /** Values written whose server settings were not read back yet. */
    private val pending = MutableStateFlow<Map<AccountId, Boolean>>(emptyMap())

    fun enabled(account: AccountId): Flow<Boolean?> = combine(features.observe(account), pending) { features, pending ->
        features?.photos?.onThisDayNotifications?.let { pending[account] ?: it }
    }.distinctUntilChanged()

    /** Writes the setting; false when the server could not be reached (the switch goes back). */
    suspend fun set(account: Account, enabled: Boolean): Boolean {
        pending.update { it + (account.id to enabled) }
        return try {
            config.setOnThisDayNotifications(credentials.credentials(account), enabled)
            features.refresh(account, force = true)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Could not store the On this day setting", e)
            false
        } finally {
            pending.update { it - account.id }
        }
    }

    private companion object {
        const val TAG = "OnThisDay"
    }
}
