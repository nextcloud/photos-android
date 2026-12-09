/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.cast.AccountCastSources
import com.nextcloud.photos.core.data.cast.CastMediaServer
import com.nextcloud.photos.core.data.cast.CastPublisher
import com.nextcloud.photos.core.data.cast.CastSources
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Chromecast's flavor-independent part (SPEC §7.2); the app binds the `CastRoute` of its flavor (the Cast SDK in gplay,
 * none in generic).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class CastDataModule {
    @Binds
    abstract fun castPublisher(impl: CastMediaServer): CastPublisher

    @Binds
    abstract fun castSources(impl: AccountCastSources): CastSources
}
