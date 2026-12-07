/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account menu's backup line (SPEC §7.18.7). */
class BackupSummaryTest {
    @Test
    fun nothingWhileBackupIsOff() {
        assertNull(BackupSummary.of(null, 3))
        assertNull(BackupSummary.of(BackupStatus(BackupPhase.OFF), 3))
        assertNull(BackupSummary.of(BackupStatus(BackupPhase.MANAGED_OFF), 3))
    }

    @Test
    fun onlyWhatTheServerConfirmedIsBackedUp() {
        assertEquals(BackupSummary.AllBackedUp, BackupSummary.of(BackupStatus(BackupPhase.UP_TO_DATE), 0))
        assertEquals(BackupSummary.NotBackedUp(4), BackupSummary.of(BackupStatus(BackupPhase.WAITING_FOR_WIFI), 4))
        assertEquals(BackupSummary.Checking, BackupSummary.of(BackupStatus(BackupPhase.CHECKING), 0))
        assertEquals(BackupSummary.NotBackedUp(2), BackupSummary.of(BackupStatus(BackupPhase.CHECKING), 2))
        assertEquals(
            BackupSummary.BackingUp(5),
            BackupSummary.of(BackupStatus(BackupPhase.UPLOADING, done = 5, total = 10), 3),
        )
        assertEquals(BackupSummary.Stopped(7), BackupSummary.of(BackupStatus(BackupPhase.PAUSED), 7))
        assertEquals(BackupSummary.Stopped(1), BackupSummary.of(BackupStatus(BackupPhase.QUOTA), 1))
    }
}
