/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import com.nextcloud.photos.BuildConfig
import com.nextcloud.photos.core.notifications.PushProxyConfig
import com.nextcloud.photos.core.notifications.daily.NotificationImages
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * The push proxy of this build (SPEC §7.21; `photos.pushProxy`, default the Nextcloud push proxy). The transport is
 * bound by the flavor: `src/fcm` (Firebase, gplay) or `src/unifiedpush` (UnifiedPush: generic, qa and dev).
 */
@Module
@InstallIn(SingletonComponent::class)
object PushModule {
    @Provides
    fun proxyConfig(): PushProxyConfig = PushProxyConfig(
        proxyServer = BuildConfig.PUSH_PROXY,
        userAgent = "Mozilla/5.0 (Android) Nextcloud-Photos/${BuildConfig.VERSION_NAME}",
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationImagesModule {
    @Binds
    abstract fun images(impl: CoilNotificationImages): NotificationImages
}
