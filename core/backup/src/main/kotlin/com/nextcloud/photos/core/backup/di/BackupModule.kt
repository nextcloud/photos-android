/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup.di

import com.nextcloud.photos.core.backup.AndroidBackupAvailability
import com.nextcloud.photos.core.backup.AndroidBackupConditions
import com.nextcloud.photos.core.backup.AndroidDeviceStorage
import com.nextcloud.photos.core.backup.AndroidMediaPermissionSource
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.backup.BackupClock
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupConditions
import com.nextcloud.photos.core.backup.BackupControl
import com.nextcloud.photos.core.backup.BackupCoordinator
import com.nextcloud.photos.core.backup.BackupLedger
import com.nextcloud.photos.core.backup.BackupLedgerReader
import com.nextcloud.photos.core.backup.BackupNextCheck
import com.nextcloud.photos.core.backup.BackupRunCleanup
import com.nextcloud.photos.core.backup.BackupRunner
import com.nextcloud.photos.core.backup.BackupScanner
import com.nextcloud.photos.core.backup.BackupScheduler
import com.nextcloud.photos.core.backup.BackupSettingsCleanup
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.backup.BackupStatusTracker
import com.nextcloud.photos.core.backup.DataStoreBackupSettingsStore
import com.nextcloud.photos.core.backup.DeviceFolderSource
import com.nextcloud.photos.core.backup.DeviceFreeUp
import com.nextcloud.photos.core.backup.DeviceMediaSource
import com.nextcloud.photos.core.backup.DeviceStorage
import com.nextcloud.photos.core.backup.FilesAutoUploadDetector
import com.nextcloud.photos.core.backup.FreeUpEstimator
import com.nextcloud.photos.core.backup.FreeUpService
import com.nextcloud.photos.core.backup.LedgerNotBackedUp
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.backup.MediaStoreDeviceFolders
import com.nextcloud.photos.core.backup.MediaStoreDeviceMedia
import com.nextcloud.photos.core.backup.NotBackedUpSource
import com.nextcloud.photos.core.backup.PhotosConfigServerFolders
import com.nextcloud.photos.core.backup.ServerFilesAutoUploadDetector
import com.nextcloud.photos.core.backup.ServerFolders
import com.nextcloud.photos.core.backup.WorkManagerBackupNextCheck
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Backup setup and settings (SPEC §7.18.1, §7.18.2), the ledger (§7.18.3) and the runs (§7.18.5). */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // one binding per interface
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

    @Binds
    abstract fun availability(impl: AndroidBackupAvailability): BackupAvailability

    @Binds
    abstract fun conditions(impl: AndroidBackupConditions): BackupConditions

    @Binds
    abstract fun statuses(impl: BackupStatusTracker): BackupStatusSource

    @Binds
    abstract fun commands(impl: BackupControl): BackupCommands

    @Binds
    abstract fun ledgerReader(impl: BackupLedger): BackupLedgerReader

    @Binds
    abstract fun notBackedUp(impl: LedgerNotBackedUp): NotBackedUpSource

    @Binds
    abstract fun freeUpEstimator(impl: DeviceFreeUp): FreeUpEstimator

    @Binds
    abstract fun deviceStorage(impl: AndroidDeviceStorage): DeviceStorage

    @Binds
    abstract fun freeUpService(impl: DeviceFreeUp): FreeUpService

    @Binds
    abstract fun nextCheck(impl: WorkManagerBackupNextCheck): BackupNextCheck

    @Binds
    @IntoSet
    abstract fun runCleanup(impl: BackupRunCleanup): AccountCleanup

    companion object {
        @Provides
        fun clock(): BackupClock = BackupClock(System::currentTimeMillis)
    }
}

/** The ledger and the runs from outside Hilt's graph: the app's start and the emulator tests. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackupLedgerEntryPoint {
    fun accounts(): AccountRepository

    fun scanner(): BackupScanner

    fun ledger(): BackupLedger

    fun commands(): BackupCommands

    fun store(): BackupSettingsStore

    fun availability(): BackupAvailability

    fun runner(): BackupRunner

    fun scheduler(): BackupScheduler

    fun coordinator(): BackupCoordinator

    fun freeUp(): DeviceFreeUp
}
