/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus

/**
 * The backup in one line, for the account menu (SPEC §7.18.7 "the account menu shows the count", as iOS §21.1.2
 * `BackupSummary`). Honest: only what the server confirmed counts (uploaded or matched); a file half uploaded is not
 * backed up.
 */
sealed interface BackupSummary {
    data object AllBackedUp : BackupSummary

    data class NotBackedUp(val count: Int) : BackupSummary

    data class BackingUp(val left: Int) : BackupSummary

    data object Checking : BackupSummary

    /** Backup waits for the user (paused, no access to the photos, server full, login). */
    data class Stopped(val count: Int) : BackupSummary

    companion object {
        /**
         * @param status the backup's status; null or off: nothing to say
         * @param notBackedUp files on the device not on the server (waiting or failed)
         */
        fun of(status: BackupStatus?, notBackedUp: Int): BackupSummary? = when (status?.phase) {
            null, BackupPhase.OFF, BackupPhase.MANAGED_OFF -> null
            BackupPhase.CHECKING -> if (notBackedUp > 0) NotBackedUp(notBackedUp) else Checking
            BackupPhase.UPLOADING -> BackingUp(maxOf(notBackedUp, status.left))
            BackupPhase.PAUSED, BackupPhase.NO_PERMISSION, BackupPhase.QUOTA, BackupPhase.LOGIN -> Stopped(notBackedUp)
            else -> if (notBackedUp > 0) NotBackedUp(notBackedUp) else AllBackedUp
        }
    }
}
