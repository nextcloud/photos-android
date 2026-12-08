/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** The settings of the widgets on the home screen, by app widget id (SPEC §7.22). */
interface WidgetConfigStore {
    suspend fun get(widgetId: Int): WidgetConfig?

    suspend fun set(widgetId: Int, config: WidgetConfig)

    /** Forgets the widgets that are not on the home screen any more. */
    suspend fun retain(widgetIds: Set<Int>)

    /**
     * The account was removed (SPEC §4.3): its widgets follow the account shown in the app from now on, and one of
     * its albums is no source any more.
     */
    suspend fun forgetAccount(account: String)
}

/** "widgets" preferences, outside Android backup (data_extraction_rules.xml keeps only "settings"). */
private val Context.widgetStore: DataStore<Preferences> by preferencesDataStore(name = "widgets")

@Singleton
class DataStoreWidgetConfigStore @Inject constructor(@param:ApplicationContext private val context: Context) :
    WidgetConfigStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun get(widgetId: Int): WidgetConfig? =
        context.widgetStore.data.first()[key(widgetId)]?.let(::decode)

    override suspend fun set(widgetId: Int, config: WidgetConfig) {
        context.widgetStore.edit { it[key(widgetId)] = json.encodeToString(WidgetConfig.serializer(), config) }
    }

    override suspend fun retain(widgetIds: Set<Int>) {
        context.widgetStore.edit { preferences ->
            preferences.asMap().keys
                .filter { it.name.removePrefix(PREFIX).toIntOrNull() !in widgetIds }
                .forEach { preferences.remove(it) }
        }
    }

    override suspend fun forgetAccount(account: String) {
        context.widgetStore.edit { preferences ->
            preferences.asMap().forEach { (key, value) ->
                val config = (value as? String)?.let(::decode) ?: return@forEach
                if (config.account == account) {
                    val source = if (config.source is WidgetSource.Album) WidgetSource.Favorites else config.source
                    preferences[stringPreferencesKey(key.name)] =
                        json.encodeToString(WidgetConfig.serializer(), config.copy(account = null, source = source))
                }
            }
        }
    }

    private fun decode(value: String): WidgetConfig? =
        runCatching { json.decodeFromString(WidgetConfig.serializer(), value) }.getOrNull()

    private fun key(widgetId: Int) = stringPreferencesKey(PREFIX + widgetId)

    private companion object {
        const val PREFIX = "widget-"
    }
}
