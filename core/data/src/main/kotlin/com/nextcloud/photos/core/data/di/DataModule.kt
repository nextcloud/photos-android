/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.CurrentAccountStore
import com.nextcloud.photos.core.data.accounts.DataStoreCurrentAccountStore
import com.nextcloud.photos.core.data.accounts.DefaultAccountRepository
import com.nextcloud.photos.core.data.accounts.DefaultSignInService
import com.nextcloud.photos.core.data.accounts.SignInService
import com.nextcloud.photos.core.data.connectivity.ConnectivityNetworkMonitor
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.features.DefaultServerFeaturesRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.data.managed.RestrictionsManagedConfigurationRepository
import com.nextcloud.photos.core.data.outbox.OutboxScheduler
import com.nextcloud.photos.core.data.outbox.WorkManagerOutboxScheduler
import com.nextcloud.photos.core.data.security.KeystoreSecretCipher
import com.nextcloud.photos.core.data.security.SecretCipher
import com.nextcloud.photos.core.data.settings.DataStoreSettingsRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds
import java.time.Clock

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds
    abstract fun accountRepository(impl: DefaultAccountRepository): AccountRepository

    @Binds
    abstract fun signInService(impl: DefaultSignInService): SignInService

    @Binds
    abstract fun currentAccountStore(impl: DataStoreCurrentAccountStore): CurrentAccountStore

    @Binds
    abstract fun serverFeaturesRepository(impl: DefaultServerFeaturesRepository): ServerFeaturesRepository

    @Binds
    abstract fun settingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun managedConfiguration(impl: RestrictionsManagedConfigurationRepository): ManagedConfigurationRepository

    @Binds
    abstract fun outboxScheduler(impl: WorkManagerOutboxScheduler): OutboxScheduler

    @Binds
    abstract fun networkMonitor(impl: ConnectivityNetworkMonitor): NetworkMonitor

    @Binds
    abstract fun secretCipher(impl: KeystoreSecretCipher): SecretCipher

    /** Modules add their per-account clean-up with @IntoSet. */
    @Multibinds
    abstract fun accountCleanups(): Set<AccountCleanup>

    @Binds
    @IntoSet
    abstract fun accountStorageCleanup(impl: AccountStorage): AccountCleanup

    @Binds
    @IntoSet
    abstract fun libraryDatabaseCleanup(impl: LibraryDatabases): AccountCleanup

    companion object {
        @Provides
        fun clock(): Clock = Clock.systemUTC()
    }
}
