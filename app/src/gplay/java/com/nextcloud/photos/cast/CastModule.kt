/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.cast

import com.nextcloud.photos.core.data.cast.CastRoute
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Chromecast through the Cast SDK and Media3's cast player (gplay, SPEC §7.2). */
@Module
@InstallIn(SingletonComponent::class)
abstract class CastModule {
    @Binds
    abstract fun castRoute(impl: GoogleCastRoute): CastRoute
}
