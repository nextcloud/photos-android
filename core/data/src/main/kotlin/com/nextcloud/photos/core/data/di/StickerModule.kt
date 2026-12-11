/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.extras.StickerBook
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** The sticker book goes with its account (SPEC §8). */
@Module
@InstallIn(SingletonComponent::class)
abstract class StickerModule {
    @Binds
    @IntoSet
    abstract fun stickerCleanup(impl: StickerBook): AccountCleanup
}
