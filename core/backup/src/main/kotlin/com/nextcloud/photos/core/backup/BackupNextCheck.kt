/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** When the backup looks for new photos next by itself (SPEC §7.18.6 "next run"). */
fun interface BackupNextCheck {
    /** Epoch milliseconds of the next periodic pass (§7.18.3), null while none is scheduled. */
    fun nextCheck(): Flow<Long?>
}

/** The periodic ledger pass of WorkManager ([BackupScanWorker.PERIODIC]); new photos also start a pass at once. */
@Singleton
class WorkManagerBackupNextCheck @Inject constructor(@param:ApplicationContext private val context: Context) :
    BackupNextCheck {
    override fun nextCheck(): Flow<Long?> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(BackupScanWorker.PERIODIC)
        .map { infos ->
            infos.firstOrNull { it.state == WorkInfo.State.ENQUEUED }?.nextScheduleTimeMillis
                ?.takeIf { it in 1 until Long.MAX_VALUE }
        }
        .distinctUntilChanged()
}
