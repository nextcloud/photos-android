/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.content.getSystemService
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.FreeUpEstimate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/**
 * Clean up's "On this phone" (SPEC §7.15, as iOS §19.3 row 5 and §22.1): the storage this device has left and what
 * "Free up space on this phone" would offer. [estimate] is null while free-up cannot run here (backup does not run,
 * MDM turned it off, or the app may see only some photos); the row opens the backup screen then, as iOS opens Backup.
 */
data class DeviceSpace(val availableBytes: Long, val estimate: FreeUpEstimate? = null) {
    val canFreeUp: Boolean get() = estimate != null
}

/** The bytes this device can still store for the user (a seam for tests). */
fun interface DeviceStorage {
    fun availableBytes(): Long
}

/**
 * What the system can make room for on the internal storage, freeable caches included (as iOS
 * `volumeAvailableCapacityForImportantUsage`); the plain free space where it cannot say.
 */
class AndroidDeviceStorage @Inject constructor(@param:ApplicationContext private val context: Context) : DeviceStorage {
    override fun availableBytes(): Long = try {
        context.getSystemService<StorageManager>()?.getAllocatableBytes(StorageManager.UUID_DEFAULT)
            ?: freeBytes()
    } catch (_: IOException) {
        freeBytes()
    }

    private fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes
}

/** [DeviceSpace] of an account, again when the ledger or the keep options change. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSpaceSource @Inject constructor(
    private val availability: BackupAvailability,
    private val managed: ManagedConfigurationRepository,
    private val permissions: MediaPermissionSource,
    private val ledger: BackupLedgerReader,
    private val store: BackupSettingsStore,
    private val estimator: FreeUpEstimator,
    private val storage: DeviceStorage,
) {
    fun space(account: AccountId): Flow<DeviceSpace> {
        val available = flow { emit(withContext(Dispatchers.IO) { storage.availableBytes() }) }
        val estimate = combine(availability.enabled, managed.configuration.map { it.disableBackup }) { on, off ->
            on && !off && permissions.state().access == MediaAccess.FULL
        }.distinctUntilChanged().flatMapLatest { canRun ->
            if (!canRun) {
                flowOf(null)
            } else {
                combine(ledger.counts(account), store.freeUpOptions) { _, options -> options }
                    .mapLatest { options -> estimator.estimate(account, options) }
            }
        }
        return combine(available, estimate) { bytes, offer -> DeviceSpace(bytes, offer) }.distinctUntilChanged()
    }
}
