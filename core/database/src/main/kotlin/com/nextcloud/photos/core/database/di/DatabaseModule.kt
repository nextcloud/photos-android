/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.di

import android.content.Context
import androidx.room.Room
import com.nextcloud.photos.core.database.accounts.AccountDao
import com.nextcloud.photos.core.database.accounts.AccountsDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun accountsDatabase(@ApplicationContext context: Context): AccountsDatabase =
        Room.databaseBuilder(context, AccountsDatabase::class.java, AccountsDatabase.NAME).build()

    @Provides
    fun accountDao(database: AccountsDatabase): AccountDao = database.accountDao()
}
