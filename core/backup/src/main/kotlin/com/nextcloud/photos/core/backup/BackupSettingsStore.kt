/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.FreeUpOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** The backup choices per account (SPEC §7.18.1, §7.18.2) and whether the first-run step was shown. */
interface BackupSettingsStore {
    fun settings(account: AccountId): Flow<BackupSettings>

    suspend fun update(account: AccountId, change: (BackupSettings) -> BackupSettings)

    /** The step after the first login was shown on this device ("Start backup" or "Not now"). */
    val offerShown: Flow<Boolean>

    suspend fun setOfferShown()

    suspend fun remove(account: AccountId)

    /** The developer switch that runs the backup engine in debuggable builds ([BackupAvailability]); off by default. */
    val developerEngine: Flow<Boolean>

    suspend fun setDeveloperEngine(on: Boolean)

    /** When the last backup run of [account] went through (epoch milliseconds), for the backup screen (§7.18.6). */
    fun lastRun(account: AccountId): Flow<Long?> = flowOf(null)

    suspend fun setLastRun(account: AccountId, time: Long) = Unit

    /** What "Free up space" keeps on this device (SPEC §7.18.8): a preference of the device, for every account. */
    val freeUpOptions: Flow<FreeUpOptions> get() = flowOf(FreeUpOptions())

    suspend fun setFreeUpOptions(options: FreeUpOptions) = Unit
}

/** "backup" preferences: not part of Android backup (only "settings" is, data_extraction_rules.xml). */
private val Context.backupStore: DataStore<Preferences> by preferencesDataStore(name = "backup")

@Singleton
class DataStoreBackupSettingsStore @Inject constructor(@param:ApplicationContext private val context: Context) :
    BackupSettingsStore {

    private val json = Json { ignoreUnknownKeys = true }

    override fun settings(account: AccountId): Flow<BackupSettings> =
        context.backupStore.data.map { decode(it[key(account)]) }.distinctUntilChanged()

    override suspend fun update(account: AccountId, change: (BackupSettings) -> BackupSettings) {
        context.backupStore.edit { preferences ->
            preferences[key(account)] =
                json.encodeToString(BackupSettings.serializer(), change(decode(preferences[key(account)])))
        }
    }

    override val offerShown: Flow<Boolean> = context.backupStore.data.map {
        it[OFFER_SHOWN] == true
    }.distinctUntilChanged()

    override suspend fun setOfferShown() {
        context.backupStore.edit { it[OFFER_SHOWN] = true }
    }

    override suspend fun remove(account: AccountId) {
        context.backupStore.edit {
            it.remove(key(account))
            it.remove(lastRunKey(account))
        }
    }

    override fun lastRun(account: AccountId): Flow<Long?> =
        context.backupStore.data.map { it[lastRunKey(account)] }.distinctUntilChanged()

    override suspend fun setLastRun(account: AccountId, time: Long) {
        context.backupStore.edit { it[lastRunKey(account)] = time }
    }

    override val freeUpOptions: Flow<FreeUpOptions> = context.backupStore.data.map { preferences ->
        preferences[FREE_UP]?.let {
            runCatching { json.decodeFromString(FreeUpOptions.serializer(), it) }
                .onFailure { error -> PhotosLog.w(TAG, "Unreadable free up options, using defaults", error) }
                .getOrNull()
        } ?: FreeUpOptions()
    }.distinctUntilChanged()

    override suspend fun setFreeUpOptions(options: FreeUpOptions) {
        context.backupStore.edit { it[FREE_UP] = json.encodeToString(FreeUpOptions.serializer(), options) }
    }

    override val developerEngine: Flow<Boolean> =
        context.backupStore.data.map { it[DEVELOPER_ENGINE] == true }.distinctUntilChanged()

    override suspend fun setDeveloperEngine(on: Boolean) {
        context.backupStore.edit { it[DEVELOPER_ENGINE] = on }
    }

    private fun decode(value: String?): BackupSettings = value?.let {
        runCatching { json.decodeFromString(BackupSettings.serializer(), it) }
            .onFailure { error -> PhotosLog.w(TAG, "Unreadable backup settings, using defaults", error) }
            .getOrNull()
    } ?: BackupSettings()

    private fun key(account: AccountId) = stringPreferencesKey("account_${account.value}")

    private fun lastRunKey(account: AccountId) = longPreferencesKey("last_run_${account.value}")

    private companion object {
        const val TAG = "BackupSettings"
        val OFFER_SHOWN = booleanPreferencesKey("offer_shown")
        val DEVELOPER_ENGINE = booleanPreferencesKey("developer_engine")
        val FREE_UP = stringPreferencesKey("free_up_options")
    }
}

/** Removing an account removes its backup choices (SPEC §4.3). */
class BackupSettingsCleanup @Inject constructor(private val store: BackupSettingsStore) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) = store.remove(accountId)
}

/** The settings of [account] as they are now. */
suspend fun BackupSettingsStore.current(account: AccountId): BackupSettings = settings(account).first()
