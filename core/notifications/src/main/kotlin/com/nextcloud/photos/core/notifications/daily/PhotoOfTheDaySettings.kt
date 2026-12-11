/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.daily

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.domain.extras.PhotoOfTheDay
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** The "Photo of the day" setting (as iOS `PhotoOfTheDaySettings`): off by default, at 9:00. */
data class PhotoOfTheDayConfig(val enabled: Boolean = false, val minutes: Int = PhotoOfTheDay.DEFAULT_TIME)

private val Context.photoOfTheDayStore: DataStore<Preferences> by preferencesDataStore(name = "photo_of_the_day")

/** The setting and which photo was shown on which day, on this device (not synced, as iOS's user defaults). */
@Singleton
class PhotoOfTheDaySettings internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.photoOfTheDayStore)

    val config: Flow<PhotoOfTheDayConfig> = store.data.map { preferences ->
        PhotoOfTheDayConfig(
            enabled = preferences[ENABLED] ?: false,
            minutes = PhotoOfTheDay.clampTime(preferences[TIME] ?: PhotoOfTheDay.DEFAULT_TIME),
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[ENABLED] = enabled }
    }

    suspend fun setTime(minutes: Int) {
        store.edit { it[TIME] = PhotoOfTheDay.clampTime(minutes) }
    }

    /** Which photo was the photo of the day on which day. */
    suspend fun history(): Map<LocalDate, Long> = decode(store.data.first()[HISTORY].orEmpty())

    /** Notes [fileId] as the photo of [day], forgetting the days that no longer matter. */
    suspend fun record(day: LocalDate, fileId: Long) {
        store.edit { preferences ->
            val history = decode(preferences[HISTORY].orEmpty()) + (day to fileId)
            preferences[HISTORY] = encode(PhotoOfTheDay.pruned(history, day))
        }
    }

    internal companion object {
        val ENABLED = booleanPreferencesKey("enabled")
        val TIME = intPreferencesKey("time")
        val HISTORY = stringPreferencesKey("history")

        /** "2026-11-24=42,2026-11-25=7", the days as iOS keys them. */
        fun encode(history: Map<LocalDate, Long>): String =
            history.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }

        fun decode(text: String): Map<LocalDate, Long> = text.split(',').mapNotNull { entry ->
            val (day, id) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return@mapNotNull null
            id.toLongOrNull()?.let { date to it }
        }.toMap()
    }
}
