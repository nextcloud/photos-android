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
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.LoadOriginals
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

    suspend fun setStackSimilar(enabled: Boolean)

    suspend fun setLibraryZoomLevel(level: LibraryZoomLevel)

    suspend fun setLoadOriginals(mode: LoadOriginals)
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
            stackSimilar = preferences[STACK_SIMILAR] ?: true,
            libraryZoomLevel = preferences[LIBRARY_ZOOM_LEVEL].toEnum(LibraryZoomLevel.ALL),
            loadOriginals = preferences[LOAD_ORIGINALS].toEnum(LoadOriginals.NEVER),
        )
    }

    override suspend fun setTheme(theme: ThemeMode) {
        context.settingsStore.edit { it[THEME] = theme.name }
    }

    override suspend fun setColors(colors: ColorMode) {
        context.settingsStore.edit { it[COLORS] = colors.name }
    }

    override suspend fun setStackSimilar(enabled: Boolean) {
        context.settingsStore.edit { it[STACK_SIMILAR] = enabled }
    }

    override suspend fun setLibraryZoomLevel(level: LibraryZoomLevel) {
        context.settingsStore.edit { it[LIBRARY_ZOOM_LEVEL] = level.name }
    }

    override suspend fun setLoadOriginals(mode: LoadOriginals) {
        context.settingsStore.edit { it[LOAD_ORIGINALS] = mode.name }
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val COLORS = stringPreferencesKey("colors")
        val STACK_SIMILAR = booleanPreferencesKey("stack_similar")
        val LIBRARY_ZOOM_LEVEL = stringPreferencesKey("library_zoom_level")
        val LOAD_ORIGINALS = stringPreferencesKey("load_originals")
    }
}
