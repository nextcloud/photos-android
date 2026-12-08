/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.widgets.DataStoreWidgetConfigStore
import com.nextcloud.photos.widgets.RepositoryWidgetLibrary
import com.nextcloud.photos.widgets.WidgetAccountCleanup
import com.nextcloud.photos.widgets.WidgetConfigStore
import com.nextcloud.photos.widgets.WidgetLibrary
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class WidgetsModule {
    @Binds
    abstract fun configs(impl: DataStoreWidgetConfigStore): WidgetConfigStore

    @Binds
    abstract fun library(impl: RepositoryWidgetLibrary): WidgetLibrary

    @Binds
    @IntoSet
    abstract fun cleanup(impl: WidgetAccountCleanup): AccountCleanup
}
