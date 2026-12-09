/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.network.push.ProxyDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * An account's push registration: its [state] and what unregistering and reading its pushes need — for the push
 * proxy the push token and the server's answer, for web push the endpoint.
 */
@Serializable
data class PushRecord(
    val state: PushRegistrationState = PushRegistrationState.PENDING,
    val pushToken: String? = null,
    val deviceIdentifier: String? = null,
    val signature: String? = null,
    val serverPublicKey: String? = null,
    val endpoint: String? = null,
) {
    /** The push proxy device, when the account is registered there. */
    val proxyDevice: ProxyDevice?
        get() {
            val identifier = deviceIdentifier ?: return null
            val signature = signature ?: return null
            val key = serverPublicKey ?: return null
            return ProxyDevice(identifier, signature, key)
        }
}

/** The accounts' push registrations, kept on this device only (not in Android backup, SPEC §12). */
interface PushRegistrations {
    val all: Flow<Map<AccountId, PushRecord>>

    suspend fun get(account: AccountId): PushRecord? = all.first()[account]

    suspend fun update(account: AccountId, change: (PushRecord?) -> PushRecord?)

    suspend fun remove(account: AccountId) = update(account) { null }

    /** The notification permission was asked for once, after the backup step (SPEC §7.21). */
    val permissionAsked: Flow<Boolean>

    suspend fun setPermissionAsked()
}

private val Context.pushStore: DataStore<Preferences> by preferencesDataStore(name = "push")

@Singleton
class DataStorePushRegistrations @Inject constructor(@param:ApplicationContext private val context: Context) :
    PushRegistrations {

    private val json = Json { ignoreUnknownKeys = true }

    override val all: Flow<Map<AccountId, PushRecord>> = context.pushStore.data.map { preferences ->
        preferences.asMap().mapNotNull { (key, value) ->
            val account = key.name.removePrefix(PREFIX).takeIf { key.name.startsWith(PREFIX) }
            val record = (value as? String)?.let(::decode)
            if (account != null && record != null) AccountId(account) to record else null
        }.toMap()
    }.distinctUntilChanged()

    override suspend fun update(account: AccountId, change: (PushRecord?) -> PushRecord?) {
        context.pushStore.edit { preferences ->
            val key = stringPreferencesKey(PREFIX + account.value)
            when (val next = change(preferences[key]?.let(::decode))) {
                null -> preferences.remove(key)
                else -> preferences[key] = json.encodeToString(PushRecord.serializer(), next)
            }
        }
    }

    override val permissionAsked: Flow<Boolean> =
        context.pushStore.data.map { it[PERMISSION_ASKED] == true }.distinctUntilChanged()

    override suspend fun setPermissionAsked() {
        context.pushStore.edit { it[PERMISSION_ASKED] = true }
    }

    private fun decode(value: String): PushRecord? =
        runCatching { json.decodeFromString(PushRecord.serializer(), value) }
            .onFailure { PhotosLog.w(TAG, "Unreadable push registration", it) }
            .getOrNull()

    private companion object {
        const val TAG = "PushRegistrations"
        const val PREFIX = "account_"
        val PERMISSION_ASKED = booleanPreferencesKey("permission_asked")
    }
}
