/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.places.PlaceNameLookup
import com.nextcloud.photos.core.data.places.PlatformPlaceNameLookup
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Finding places by name with the device's location service (SPEC §7.16). */
@Module
@InstallIn(SingletonComponent::class)
abstract class PlacesModule {
    @Binds
    abstract fun placeNameLookup(impl: PlatformPlaceNameLookup): PlaceNameLookup
}
