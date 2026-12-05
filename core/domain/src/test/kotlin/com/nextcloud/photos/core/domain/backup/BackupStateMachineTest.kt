/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupStateMachineTest {
    @Test
    fun theIosPathsAreAllowed() {
        val paths = listOf(
            listOf(BackupState.PENDING, BackupState.RECONCILING, BackupState.MATCHED),
            listOf(
                BackupState.PENDING,
                BackupState.RECONCILING,
                BackupState.QUEUED,
                BackupState.UPLOADING,
                BackupState.UPLOADED,
            ),
            listOf(BackupState.RECONCILING, BackupState.QUEUED, BackupState.UPLOADING, BackupState.FAILED),
            listOf(BackupState.FAILED, BackupState.QUEUED, BackupState.UPLOADING, BackupState.MATCHED),
            listOf(BackupState.PENDING, BackupState.SKIPPED, BackupState.PENDING),
        )
        paths.forEach { path ->
            path.zipWithNext().forEach { (from, to) -> assertTrue("$from → $to", BackupStateMachine.canMove(from, to)) }
        }
    }

    @Test
    fun whatIsOnTheServerNeverLeavesIt() {
        for (from in listOf(BackupState.UPLOADED, BackupState.MATCHED)) {
            for (to in BackupState.entries.filter { it != from }) {
                assertFalse("$from → $to", BackupStateMachine.canMove(from, to))
            }
            assertThrows(IllegalArgumentException::class.java) { BackupStateMachine.move(from, BackupState.PENDING) }
            assertEquals(from, BackupStateMachine.onDeviceChange(from))
        }
        assertFalse(BackupStateMachine.canMove(BackupState.PENDING, BackupState.UPLOADED))
    }

    @Test
    fun aChangedFileStartsAgainUnlessItIsSafeOrSkipped() {
        for (state in listOf(
            BackupState.PENDING,
            BackupState.RECONCILING,
            BackupState.QUEUED,
            BackupState.UPLOADING,
            BackupState.FAILED,
        )) {
            assertEquals(BackupState.PENDING, BackupStateMachine.onDeviceChange(state))
            assertTrue(BackupStateMachine.canMove(state, BackupState.PENDING))
        }
        assertEquals(BackupState.SKIPPED, BackupStateMachine.onDeviceChange(BackupState.SKIPPED))
    }
}
