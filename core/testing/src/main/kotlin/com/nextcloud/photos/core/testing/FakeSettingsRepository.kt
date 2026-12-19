/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.model.AppLockTimeout
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.LoadOriginals
import com.nextcloud.photos.core.model.OfflineQuality
import com.nextcloud.photos.core.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Settings in memory. */
@Suppress("TooManyFunctions") // one setter per setting
class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    override val settings = MutableStateFlow(initial)

    override suspend fun setTheme(theme: ThemeMode) = settings.update { it.copy(theme = theme) }

    override suspend fun setColors(colors: ColorMode) = settings.update { it.copy(colors = colors) }

    override suspend fun setStackSimilar(enabled: Boolean) = settings.update { it.copy(stackSimilar = enabled) }

    override suspend fun setLibraryZoomLevel(level: LibraryZoomLevel) =
        settings.update { it.copy(libraryZoomLevel = level) }

    override suspend fun setLoadOriginals(mode: LoadOriginals) = settings.update { it.copy(loadOriginals = mode) }

    override suspend fun setOfflineQuality(quality: OfflineQuality) =
        settings.update { it.copy(offlineQuality = quality) }

    override suspend fun setOfflineWifiOnly(enabled: Boolean) = settings.update { it.copy(offlineWifiOnly = enabled) }

    override suspend fun setPreviewCacheLimit(bytes: Long) = settings.update { it.copy(previewCacheLimit = bytes) }

    override suspend fun setAlbumsSortOrder(order: AlbumSortOrder) = settings.update {
        it.copy(albumsSortOrder = order)
    }

    override suspend fun setAlbumPhotosSortOrder(order: AlbumPhotosSortOrder) =
        settings.update { it.copy(albumPhotosSortOrder = order) }

    override suspend fun setShowMemories(enabled: Boolean) = settings.update { it.copy(showMemories = enabled) }

    override suspend fun setRecognizeContent(enabled: Boolean) = settings.update { it.copy(recognizeContent = enabled) }

    override suspend fun setCullingAutoAdvance(enabled: Boolean) =
        settings.update { it.copy(cullingAutoAdvance = enabled) }

    override suspend fun setFindSimilar(enabled: Boolean) = settings.update { it.copy(findSimilar = enabled) }

    override suspend fun setSlideshowMusic(name: String?) = settings.update { it.copy(slideshowMusic = name) }

    override suspend fun setAppLock(enabled: Boolean) = settings.update { it.copy(appLock = enabled) }

    override suspend fun setAppLockTimeout(timeout: AppLockTimeout) = settings.update {
        it.copy(appLockTimeout = timeout)
    }

    override suspend fun setAppLockHideInRecents(enabled: Boolean) =
        settings.update { it.copy(appLockHideInRecents = enabled) }
}
