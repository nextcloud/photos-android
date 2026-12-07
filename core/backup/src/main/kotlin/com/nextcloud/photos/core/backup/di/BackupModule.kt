/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup.di

import com.nextcloud.photos.core.backup.AndroidMediaPermissionSource
import com.nextcloud.photos.core.backup.BackupClock
import com.nextcloud.photos.core.backup.BackupLedger
import com.nextcloud.photos.core.backup.BackupScanner
import com.nextcloud.photos.core.backup.BackupSettingsCleanup
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.DataStoreBackupSettingsStore
import com.nextcloud.photos.core.backup.DeviceFolderSource
import com.nextcloud.photos.core.backup.DeviceMediaSource
import com.nextcloud.photos.core.backup.FilesAutoUploadDetector
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.backup.MediaStoreDeviceFolders
import com.nextcloud.photos.core.backup.MediaStoreDeviceMedia
import com.nextcloud.photos.core.backup.PhotosConfigServerFolders
import com.nextcloud.photos.core.backup.ServerFilesAutoUploadDetector
import com.nextcloud.photos.core.backup.ServerFolders
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Backup setup and settings (SPEC §7.18.1, §7.18.2) and the ledger (§7.18.3). */
@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {
    @Binds
    abstract fun settingsStore(impl: DataStoreBackupSettingsStore): BackupSettingsStore

    @Binds
    @IntoSet
    abstract fun settingsCleanup(impl: BackupSettingsCleanup): AccountCleanup

    @Binds
    abstract fun deviceFolders(impl: MediaStoreDeviceFolders): DeviceFolderSource

    @Binds
    abstract fun permissions(impl: AndroidMediaPermissionSource): MediaPermissionSource

    @Binds
    abstract fun serverFolders(impl: PhotosConfigServerFolders): ServerFolders

    @Binds
    abstract fun filesDetector(impl: ServerFilesAutoUploadDetector): FilesAutoUploadDetector

    @Binds
    abstract fun deviceMedia(impl: MediaStoreDeviceMedia): DeviceMediaSource

    companion object {
        @Provides
        fun clock(): BackupClock = BackupClock(System::currentTimeMillis)
    }
}

/** The ledger from outside Hilt's graph: the emulator tests, which run the scanner while backup is still off. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackupLedgerEntryPoint {
    fun accounts(): AccountRepository

    fun scanner(): BackupScanner

    fun ledger(): BackupLedger
}
