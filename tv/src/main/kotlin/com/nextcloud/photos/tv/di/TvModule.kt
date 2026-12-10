/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.di

import com.nextcloud.photos.tv.login.LibraryTvLoginFlow
import com.nextcloud.photos.tv.login.TvLoginFlow
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TvModule {
    @Binds
    abstract fun loginFlow(impl: LibraryTvLoginFlow): TvLoginFlow
}
