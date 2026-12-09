/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.model.BackupPhase
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * "Back up now" of the launcher shortcut and the assistant (SPEC §7.23, as iOS `BackUpNowIntent`): a run of the account
 * shown starts at once, also when it was paused. Backup that is off, not set up, without access to the photos or
 * turned off by the administrator is not turned on from here: the backup screen, which opens too, says why.
 */
class BackUpNow @Inject constructor(
    private val accounts: AccountRepository,
    private val status: BackupStatusSource,
    private val commands: BackupCommands,
) {
    /** True when a run was started. */
    suspend operator fun invoke(): Boolean {
        val account = accounts.currentAccount.first() ?: return false
        if (status.status(account.id).first().phase in NOT_STARTED) return false
        commands.backUpNow(account.id)
        return true
    }

    private companion object {
        val NOT_STARTED = setOf(BackupPhase.OFF, BackupPhase.MANAGED_OFF, BackupPhase.NO_PERMISSION)
    }
}
