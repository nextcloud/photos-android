/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** The daily wallpaper from an album (SPEC §7.22); the app binds its scheduler. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WallpaperModule {
    @Binds
    @IntoSet
    abstract fun wallpaperCleanup(impl: WallpaperRotationStore): AccountCleanup
}
