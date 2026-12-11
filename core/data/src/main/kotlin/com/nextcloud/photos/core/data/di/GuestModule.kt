/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.guest.GuestModeStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Guest Mode (SPEC §8). */
@Module
@InstallIn(SingletonComponent::class)
abstract class GuestModule {
    @Binds
    @IntoSet
    abstract fun guestCleanup(impl: GuestModeStore): AccountCleanup
}
