/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.shortcuts.AlbumShortcuts
import com.nextcloud.photos.shortcuts.AppSearchIndex
import com.nextcloud.photos.shortcuts.DataStoreRecentAlbumStore
import com.nextcloud.photos.shortcuts.LauncherShortcuts
import com.nextcloud.photos.shortcuts.RecentAlbumStore
import com.nextcloud.photos.shortcuts.RepositorySurfaceLibrary
import com.nextcloud.photos.shortcuts.ShortcutsAccountCleanup
import com.nextcloud.photos.shortcuts.SurfaceLibrary
import com.nextcloud.photos.shortcuts.SystemSearchIndex
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class ShortcutsModule {
    @Binds
    abstract fun albumShortcuts(impl: LauncherShortcuts): AlbumShortcuts

    @Binds
    abstract fun index(impl: AppSearchIndex): SystemSearchIndex

    @Binds
    abstract fun recents(impl: DataStoreRecentAlbumStore): RecentAlbumStore

    @Binds
    abstract fun library(impl: RepositorySurfaceLibrary): SurfaceLibrary

    @Binds
    @IntoSet
    abstract fun cleanup(impl: ShortcutsAccountCleanup): AccountCleanup
}
