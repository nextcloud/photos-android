/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.res.Resources
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus

/** The short status line of an account's backup ("Up to date", "Backing up 12 of 340", "Waiting for Wi-Fi"). */
object BackupStatusText {
    private val LINES = mapOf(
        BackupPhase.OFF to R.string.backup_status_off,
        BackupPhase.MANAGED_OFF to R.string.backup_status_managed_off,
        BackupPhase.NO_PERMISSION to R.string.backup_status_no_permission,
        BackupPhase.UP_TO_DATE to R.string.backup_status_up_to_date,
        BackupPhase.CHECKING to R.string.backup_status_checking,
        BackupPhase.PAUSED to R.string.backup_status_paused,
        BackupPhase.WAITING_FOR_WIFI to R.string.backup_status_wifi,
        BackupPhase.WAITING_FOR_CHARGING to R.string.backup_status_charging,
        BackupPhase.WAITING_FOR_NETWORK to R.string.backup_status_network,
        BackupPhase.BATTERY_SAVER to R.string.backup_status_battery_saver,
        BackupPhase.DATA_SAVER to R.string.backup_status_data_saver,
        BackupPhase.QUOTA to R.string.backup_status_quota,
        BackupPhase.LOGIN to R.string.backup_status_login,
    )

    fun of(resources: Resources, status: BackupStatus): String = when (status.phase) {
        BackupPhase.WAITING ->
            resources.getQuantityString(R.plurals.backup_status_waiting, status.total, status.total)

        BackupPhase.UPLOADING -> resources.getString(R.string.backup_status_uploading, current(status), status.total)

        else -> resources.getString(LINES.getValue(status.phase))
    }

    /** The number of the file being uploaded ("12" of 340). */
    fun current(status: BackupStatus): Int = (status.done + status.failed + 1).coerceAtMost(status.total)
}
