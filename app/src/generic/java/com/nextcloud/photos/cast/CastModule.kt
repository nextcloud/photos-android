/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.cast

import com.nextcloud.photos.core.data.cast.CastRoute
import com.nextcloud.photos.core.data.cast.NoCastRoute
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** No Chromecast without Google Play services (F-Droid, SPEC §7.2): no Cast button, nothing to discover. */
@Module
@InstallIn(SingletonComponent::class)
object CastModule {
    @Provides
    fun castRoute(): CastRoute = NoCastRoute
}
