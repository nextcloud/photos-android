/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the widgets in line with the app (SPEC §7.22), from the app's start on: the photo widgets are drawn anew at
 * once when app lock is switched (no photo while it is on, §12) and when accounts are added, removed or switched; the
 * backup widget exists only while the backup engine runs (as the Quick Settings tiles) and follows its status: a new
 * phase at once, progress at most once a minute (as iOS).
 */
@Singleton
class WidgetUpdates @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val availability: BackupAvailability,
    private val backupStatus: BackupStatusSource,
    private val scheduler: WidgetScheduler,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: CoroutineScope) {
        scope.launch { scheduler.reschedule() }
        scope.launch {
            combine(
                settings.settings.map { it.appLock }.distinctUntilChanged(),
                accounts.accounts.map { list -> list.map { it.id } }.distinctUntilChanged(),
                accounts.currentAccount.map { it?.id }.distinctUntilChanged(),
            ) { lock, all, current -> Triple(lock, all, current) }
                .drop(1)
                .collectLatest { scheduler.updatePhotoWidgets() }
        }
        scope.launch {
            availability.enabled.distinctUntilChanged().flatMapLatest { enabled ->
                setBackupWidget(enabled)
                if (enabled) backupStatusOfCurrentAccount() else emptyFlow()
            }.collectLatest { phase ->
                if (phase != lastPhase) {
                    lastPhase = phase
                } else {
                    delay((lastBackupUpdate + BACKUP_THROTTLE_MILLIS - System.currentTimeMillis()).coerceAtLeast(0))
                }
                lastBackupUpdate = System.currentTimeMillis()
                scheduler.updateBackup()
            }
        }
    }

    private var lastPhase: BackupPhase? = null
    private var lastBackupUpdate = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun backupStatusOfCurrentAccount() = accounts.currentAccount.map { it?.id }.distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else backupStatus.status(id).map { it.phase to it } }
        .distinctUntilChanged()
        .map { it?.first }

    private fun setBackupWidget(enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, BackupWidgetReceiver::class.java),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }.onFailure { PhotosLog.w(TAG, "Backup widget not switched", it) }
    }

    private companion object {
        const val TAG = "Widgets"
        const val BACKUP_THROTTLE_MILLIS = 60_000L
    }
}

/** Removing an account (SPEC §4.3): its widgets forget it and are drawn anew. */
class WidgetAccountCleanup @Inject constructor(
    private val configs: WidgetConfigStore,
    private val scheduler: WidgetScheduler,
) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        configs.forgetAccount(accountId.value)
        scheduler.updatePhotoWidgets()
    }
}
