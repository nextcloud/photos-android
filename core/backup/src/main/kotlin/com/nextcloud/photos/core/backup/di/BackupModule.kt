/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup.di

import com.nextcloud.photos.core.backup.AndroidMediaPermissionSource
import com.nextcloud.photos.core.backup.BackupSettingsCleanup
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.DataStoreBackupSettingsStore
import com.nextcloud.photos.core.backup.DeviceFolderSource
import com.nextcloud.photos.core.backup.FilesAutoUploadDetector
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.backup.MediaStoreDeviceFolders
import com.nextcloud.photos.core.backup.PhotosConfigServerFolders
import com.nextcloud.photos.core.backup.ServerFilesAutoUploadDetector
import com.nextcloud.photos.core.backup.ServerFolders
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Backup setup and settings (SPEC §7.18.1, §7.18.2). */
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
}
