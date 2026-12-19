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
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.LoadOriginals
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Suppress("TooManyFunctions") // one setter per setting (SPEC §7.25)
interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setTheme(theme: ThemeMode)

    suspend fun setColors(colors: ColorMode)

    suspend fun setStackSimilar(enabled: Boolean)

    suspend fun setLibraryZoomLevel(level: LibraryZoomLevel)

    suspend fun setLoadOriginals(mode: LoadOriginals)

    suspend fun setOfflineQuality(quality: OfflineQuality)

    suspend fun setOfflineWifiOnly(enabled: Boolean)

    suspend fun setPreviewCacheLimit(bytes: Long)

    suspend fun setAlbumsSortOrder(order: AlbumSortOrder)

    suspend fun setAlbumPhotosSortOrder(order: AlbumPhotosSortOrder)

    suspend fun setShowMemories(enabled: Boolean)

    suspend fun setSlideshowMusic(name: String?)

    suspend fun setAppLock(enabled: Boolean)

    suspend fun setAppLockTimeout(timeout: AppLockTimeout)

    suspend fun setAppLockHideInRecents(enabled: Boolean)

    suspend fun setRecognizeContent(enabled: Boolean)

    suspend fun setCullingAutoAdvance(enabled: Boolean)

    /** "Find similar photos" (SPEC §7.15); turning it off goes through `SimilarComparison`, which deletes. */
    suspend fun setFindSimilar(enabled: Boolean)
}

/** "settings" preferences: the one file Android backup may keep (data_extraction_rules.xml). */
private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
@Suppress("TooManyFunctions") // one setter per setting
class DataStoreSettingsRepository @Inject constructor(@param:ApplicationContext private val context: Context) :
    SettingsRepository {

    override val settings: Flow<AppSettings> = context.settingsStore.data.map { preferences ->
        AppSettings(
            theme = preferences[THEME].toEnum(ThemeMode.SYSTEM),
            colors = preferences[COLORS].toEnum(ColorMode.SERVER),
            stackSimilar = preferences[STACK_SIMILAR] ?: true,
            libraryZoomLevel = preferences[LIBRARY_ZOOM_LEVEL].toEnum(LibraryZoomLevel.ALL),
            loadOriginals = preferences[LOAD_ORIGINALS].toEnum(LoadOriginals.NEVER),
            offlineQuality = preferences[OFFLINE_QUALITY].toEnum(OfflineQuality.ORIGINALS),
            offlineWifiOnly = preferences[OFFLINE_WIFI_ONLY] ?: true,
            previewCacheLimit = preferences[PREVIEW_CACHE_LIMIT] ?: AppSettings.DEFAULT_PREVIEW_CACHE_LIMIT,
            albumsSortOrder = preferences[ALBUMS_SORT_ORDER].toEnum(AlbumSortOrder.DEFAULT),
            albumPhotosSortOrder = preferences[ALBUM_PHOTOS_SORT_ORDER].toEnum(AlbumPhotosSortOrder.DEFAULT),
            showMemories = preferences[SHOW_MEMORIES] ?: true,
            slideshowMusic = preferences[SLIDESHOW_MUSIC],
            appLock = preferences[APP_LOCK] ?: false,
            appLockTimeout = preferences[APP_LOCK_TIMEOUT].toEnum(AppLockTimeout.IMMEDIATELY),
            appLockHideInRecents = preferences[APP_LOCK_HIDE_IN_RECENTS] ?: true,
            recognizeContent = preferences[RECOGNIZE_CONTENT] ?: false,
            cullingAutoAdvance = preferences[CULLING_AUTO_ADVANCE] ?: true,
            findSimilar = preferences[FIND_SIMILAR] ?: true,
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

    override suspend fun setOfflineQuality(quality: OfflineQuality) {
        context.settingsStore.edit { it[OFFLINE_QUALITY] = quality.name }
    }

    override suspend fun setOfflineWifiOnly(enabled: Boolean) {
        context.settingsStore.edit { it[OFFLINE_WIFI_ONLY] = enabled }
    }

    override suspend fun setPreviewCacheLimit(bytes: Long) {
        context.settingsStore.edit { it[PREVIEW_CACHE_LIMIT] = bytes }
    }

    override suspend fun setAlbumsSortOrder(order: AlbumSortOrder) {
        context.settingsStore.edit { it[ALBUMS_SORT_ORDER] = order.name }
    }

    override suspend fun setAlbumPhotosSortOrder(order: AlbumPhotosSortOrder) {
        context.settingsStore.edit { it[ALBUM_PHOTOS_SORT_ORDER] = order.name }
    }

    override suspend fun setRecognizeContent(enabled: Boolean) {
        context.settingsStore.edit { it[RECOGNIZE_CONTENT] = enabled }
    }

    override suspend fun setCullingAutoAdvance(enabled: Boolean) {
        context.settingsStore.edit { it[CULLING_AUTO_ADVANCE] = enabled }
    }

    override suspend fun setFindSimilar(enabled: Boolean) {
        context.settingsStore.edit { it[FIND_SIMILAR] = enabled }
    }

    override suspend fun setShowMemories(enabled: Boolean) {
        context.settingsStore.edit { it[SHOW_MEMORIES] = enabled }
    }

    override suspend fun setSlideshowMusic(name: String?) {
        context.settingsStore.edit { if (name == null) it.remove(SLIDESHOW_MUSIC) else it[SLIDESHOW_MUSIC] = name }
    }

    override suspend fun setAppLock(enabled: Boolean) {
        context.settingsStore.edit { it[APP_LOCK] = enabled }
    }

    override suspend fun setAppLockTimeout(timeout: AppLockTimeout) {
        context.settingsStore.edit { it[APP_LOCK_TIMEOUT] = timeout.name }
    }

    override suspend fun setAppLockHideInRecents(enabled: Boolean) {
        context.settingsStore.edit { it[APP_LOCK_HIDE_IN_RECENTS] = enabled }
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        enumValues<T>().firstOrNull { it.name == this } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val COLORS = stringPreferencesKey("colors")
        val STACK_SIMILAR = booleanPreferencesKey("stack_similar")
        val LIBRARY_ZOOM_LEVEL = stringPreferencesKey("library_zoom_level")
        val LOAD_ORIGINALS = stringPreferencesKey("load_originals")
        val OFFLINE_QUALITY = stringPreferencesKey("offline_quality")
        val OFFLINE_WIFI_ONLY = booleanPreferencesKey("offline_wifi_only")
        val PREVIEW_CACHE_LIMIT = longPreferencesKey("preview_cache_limit")
        val ALBUMS_SORT_ORDER = stringPreferencesKey("albums_sort_order")
        val ALBUM_PHOTOS_SORT_ORDER = stringPreferencesKey("album_photos_sort_order")
        val SHOW_MEMORIES = booleanPreferencesKey("show_memories")
        val RECOGNIZE_CONTENT = booleanPreferencesKey("recognize_content")
        val CULLING_AUTO_ADVANCE = booleanPreferencesKey("culling_auto_advance")
        val FIND_SIMILAR = booleanPreferencesKey("find_similar")
        val SLIDESHOW_MUSIC = stringPreferencesKey("slideshow_music")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val APP_LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
        val APP_LOCK_HIDE_IN_RECENTS = booleanPreferencesKey("app_lock_hide_in_recents")
    }
}
