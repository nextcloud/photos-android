/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** "session" preferences: account data, so excluded from Android backup (SPEC §12). */
private val Context.sessionStore: DataStore<Preferences> by preferencesDataStore(name = "session")

@Singleton
class DataStoreCurrentAccountStore @Inject constructor(@param:ApplicationContext private val context: Context) :
    CurrentAccountStore {

    override val currentId: Flow<String?> = context.sessionStore.data.map { it[CURRENT_ACCOUNT] }

    override suspend fun setCurrentId(id: String?) {
        context.sessionStore.edit { preferences ->
            if (id == null) preferences.remove(CURRENT_ACCOUNT) else preferences[CURRENT_ACCOUNT] = id
        }
    }

    private companion object {
        val CURRENT_ACCOUNT = stringPreferencesKey("current_account_id")
    }
}
