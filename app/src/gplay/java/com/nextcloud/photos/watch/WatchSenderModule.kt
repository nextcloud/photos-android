/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** gplay and qa: the digest goes to the Wear OS app over the Wearable Data Layer (SPEC §10). */
@Module
@InstallIn(SingletonComponent::class)
abstract class WatchSenderModule {
    @Binds
    abstract fun sender(impl: DataLayerWatchSender): WatchSender
}
