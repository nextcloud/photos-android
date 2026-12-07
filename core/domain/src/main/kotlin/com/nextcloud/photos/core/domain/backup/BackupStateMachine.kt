/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupState.FAILED
import com.nextcloud.photos.core.model.BackupState.MATCHED
import com.nextcloud.photos.core.model.BackupState.PENDING
import com.nextcloud.photos.core.model.BackupState.QUEUED
import com.nextcloud.photos.core.model.BackupState.RECONCILING
import com.nextcloud.photos.core.model.BackupState.SKIPPED
import com.nextcloud.photos.core.model.BackupState.UPLOADED
import com.nextcloud.photos.core.model.BackupState.UPLOADING

/**
 * The states of the backup ledger and how a file moves between them (SPEC §7.18.3, as iOS):
 * `pending → reconciling → matched | queued → uploading → uploaded | failed | skipped`.
 *
 * What is on the server ([BackupState.isOnServer]) never leaves it: a re-scan never uploads it again (§7.18.4).
 */
object BackupStateMachine {
    private val transitions: Map<BackupState, Set<BackupState>> = mapOf(
        PENDING to setOf(RECONCILING, MATCHED, QUEUED, SKIPPED),
        RECONCILING to setOf(PENDING, MATCHED, QUEUED, FAILED),
        QUEUED to setOf(PENDING, UPLOADING, MATCHED, SKIPPED),
        // An upload that finds the destination taken (If-None-Match) is a match; a pause queues it again; a file that
        // changed meanwhile starts again.
        UPLOADING to setOf(PENDING, QUEUED, UPLOADED, MATCHED, FAILED),
        FAILED to setOf(PENDING, RECONCILING, QUEUED, SKIPPED),
        SKIPPED to setOf(PENDING),
        MATCHED to emptySet(),
        UPLOADED to emptySet(),
    )

    fun canMove(from: BackupState, to: BackupState): Boolean = from == to || to in transitions.getValue(from)

    /** [to] when the ledger allows it, otherwise an error: a bug must never make an uploaded file wait again. */
    fun move(from: BackupState, to: BackupState): BackupState {
        require(canMove(from, to)) { "Backup state cannot go from $from to $to" }
        return to
    }

    /**
     * The file changed on the device (other bytes: size or modification time): what was not on the server starts
     * again, what is on the server stays (backup is additive, §7.18.2).
     */
    fun onDeviceChange(state: BackupState): BackupState = if (state.isOnServer || state == SKIPPED) state else PENDING
}
