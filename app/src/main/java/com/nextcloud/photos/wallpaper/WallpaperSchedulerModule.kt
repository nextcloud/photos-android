/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wallpaper

import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class WallpaperSchedulerModule {
    @Binds
    abstract fun scheduler(impl: WorkManagerWallpaperScheduler): WallpaperRotationScheduler
}
