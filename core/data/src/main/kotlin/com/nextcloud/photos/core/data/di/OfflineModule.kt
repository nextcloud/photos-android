/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.offline.HttpOfflineDownloader
import com.nextcloud.photos.core.data.offline.OfflineAlbumRefresher
import com.nextcloud.photos.core.data.offline.OfflineDownloader
import com.nextcloud.photos.core.data.offline.OfflineScheduler
import com.nextcloud.photos.core.data.offline.OfflineWorkCleanup
import com.nextcloud.photos.core.data.offline.RepositoryOfflineAlbumRefresher
import com.nextcloud.photos.core.data.offline.WorkManagerOfflineScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Available offline (SPEC §7.19). */
@Module
@InstallIn(SingletonComponent::class)
abstract class OfflineModule {
    @Binds
    abstract fun offlineDownloader(impl: HttpOfflineDownloader): OfflineDownloader

    @Binds
    abstract fun offlineAlbumRefresher(impl: RepositoryOfflineAlbumRefresher): OfflineAlbumRefresher

    @Binds
    abstract fun offlineScheduler(impl: WorkManagerOfflineScheduler): OfflineScheduler

    @Binds
    @IntoSet
    abstract fun offlineCleanup(impl: OfflineWorkCleanup): AccountCleanup
}
