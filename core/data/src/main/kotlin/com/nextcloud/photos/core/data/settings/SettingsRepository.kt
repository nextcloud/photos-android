/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setTheme(theme: ThemeMode)

    suspend fun setColors(colors: ColorMode)
}

/** "settings" preferences: the one file Android backup may keep (data_extraction_rules.xml). */
private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class DataStoreSettingsRepository @Inject constructor(@param:ApplicationContext private val context: Context) :
    SettingsRepository {

    override val settings: Flow<AppSettings> = context.settingsStore.data.map { preferences ->
        AppSettings(
            theme = preferences[THEME].toEnum(ThemeMode.SYSTEM),
            colors = preferences[COLORS].toEnum(ColorMode.SERVER),
        )
    }

    override suspend fun setTheme(theme: ThemeMode) {
        context.settingsStore.edit { it[THEME] = theme.name }
    }

    override suspend fun setColors(colors: ColorMode) {
        context.settingsStore.edit { it[COLORS] = colors.name }
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val COLORS = stringPreferencesKey("colors")
    }
}
