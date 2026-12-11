/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.wallpaper

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Which screens the daily wallpaper is set on. */
enum class WallpaperTarget { HOME, LOCK, BOTH }

/** The album the wallpaper changes from every day (SPEC §7.22), and which photo it shows. */
data class WallpaperRotationConfig(
    val account: AccountId,
    val albumId: Long,
    val albumName: String,
    val target: WallpaperTarget = WallpaperTarget.BOTH,
    /** The day ([java.time.LocalDate.toEpochDay]) the wallpaper was last set, and with which photo. */
    val lastDay: Long? = null,
    val lastFileId: Long? = null,
)

/** Plans the daily change; bound in the app, which sets the wallpaper. */
fun interface WallpaperRotationScheduler {
    /** The rotation was started, changed or stopped: set today's wallpaper now and plan the next days. */
    fun changed()
}

private val Context.wallpaperStore: DataStore<Preferences> by preferencesDataStore(name = "wallpaper_rotation")

/** The rotation on this device (one album at a time); removed with its account. */
@Singleton
class WallpaperRotationStore internal constructor(private val store: DataStore<Preferences>) : AccountCleanup {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.wallpaperStore)

    val config: Flow<WallpaperRotationConfig?> = store.data.map { preferences ->
        val account = preferences[ACCOUNT] ?: return@map null
        val album = preferences[ALBUM] ?: return@map null
        WallpaperRotationConfig(
            account = AccountId(account),
            albumId = album,
            albumName = preferences[NAME].orEmpty(),
            target = preferences[TARGET]?.let { runCatching { WallpaperTarget.valueOf(it) }.getOrNull() }
                ?: WallpaperTarget.BOTH,
            lastDay = preferences[LAST_DAY],
            lastFileId = preferences[LAST_FILE],
        )
    }

    suspend fun current(): WallpaperRotationConfig? = config.first()

    suspend fun start(account: AccountId, albumId: Long, albumName: String, target: WallpaperTarget) {
        store.edit {
            it.clear()
            it[ACCOUNT] = account.value
            it[ALBUM] = albumId
            it[NAME] = albumName
            it[TARGET] = target.name
        }
    }

    suspend fun stop() {
        store.edit { it.clear() }
    }

    /** Notes that the wallpaper shows [fileId] since [day]. */
    suspend fun shown(day: Long, fileId: Long) {
        store.edit {
            if (it[ALBUM] == null) return@edit
            it[LAST_DAY] = day
            it[LAST_FILE] = fileId
        }
    }

    override suspend fun cleanUp(accountId: AccountId) {
        store.edit { if (it[ACCOUNT] == accountId.value) it.clear() }
    }

    private companion object {
        val ACCOUNT = stringPreferencesKey("account")
        val ALBUM = longPreferencesKey("album")
        val NAME = stringPreferencesKey("name")
        val TARGET = stringPreferencesKey("target")
        val LAST_DAY = longPreferencesKey("last_day")
        val LAST_FILE = longPreferencesKey("last_file")
    }
}
