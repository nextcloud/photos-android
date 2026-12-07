/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.backup.BackupLedgerReader
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The backup screen's state from the ledger, the settings and the runs, and its commands (SPEC §7.18.6). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class BackupOverviewViewModelTest {
    private val account =
        Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    private val store = FakeBackupSettingsStore()
    private val availability = FakeBackupAvailability().apply { developerEngine.value = true }
    private val commands = RecordingBackupCommands()
    private val camera = BackupFolder(relativePath = "DCIM/Camera/", name = "Camera", enabled = true)
    private val off = BackupFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots", enabled = false)
    private val failed = BackupLedgerItem(
        mediaStoreId = 5,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_5.jpg",
        mimeType = "image/jpeg",
        video = false,
        size = 1,
        dateTaken = null,
        dateModified = 0,
        dateAdded = 0,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = BackupState.FAILED,
        remotePath = null,
        lastError = "REJECTED",
        firstSeen = 0,
        updatedAt = 0,
    )
    private val ledger = object : BackupLedgerReader {
        override fun counts(account: AccountId): Flow<Map<BackupState, Int>> = flowOf(
            mapOf(
                BackupState.UPLOADED to 10,
                BackupState.MATCHED to 20,
                BackupState.QUEUED to 3,
                BackupState.PENDING to 1,
                BackupState.FAILED to 1,
                BackupState.SKIPPED to 7,
            ),
        )

        override fun notBackedUp(account: AccountId): Flow<List<BackupLedgerItem>> = flowOf(listOf(failed))

        override fun failed(account: AccountId): Flow<List<BackupLedgerItem>> = flowOf(listOf(failed))

        override fun folderCounts(account: AccountId): Flow<Map<String, Map<BackupState, Int>>> = flowOf(
            mapOf(
                "DCIM/Camera/" to mapOf(BackupState.UPLOADED to 10, BackupState.FAILED to 1),
                // A folder switched off whose files are still in the ledger.
                "DCIM/Old/" to mapOf(BackupState.MATCHED to 20),
            ),
        )

        override fun item(account: AccountId, mediaStoreId: Long): Flow<BackupLedgerItem?> = flowOf(null)
    }

    private fun viewModel() = BackupOverviewViewModel(
        accounts = FakeAccountRepository(listOf(account)),
        store = store,
        ledger = ledger,
        permissions = { MediaPermissionState(MediaAccess.FULL, location = true) },
        availability = availability,
        managed = object : ManagedConfigurationRepository {
            override val configuration: Flow<ManagedConfiguration> = flowOf(ManagedConfiguration())

            override fun current() = ManagedConfiguration()
        },
        statuses = { flowOf(BackupStatus(BackupPhase.WAITING, total = 4)) },
        nextCheck = { flowOf(NEXT) },
        commands = commands,
        estimator = { _, options -> if (options.keepFavorites) FreeUpEstimate(12, 345_000_000) else FreeUpEstimate() },
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun countsFailedFilesAndFoldersComeFromTheLedger() = runTest {
        store.update(account.id) { BackupSettings(wanted = true, setUp = true, folders = listOf(camera, off)) }
        store.setLastRun(account.id, LAST)
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        val state = viewModel.state.first { it.loaded }

        assertTrue(state.on)
        assertEquals(BackupCounts(backedUp = 10, onServer = 20, waiting = 4, failed = 1, skipped = 7), state.counts)
        assertEquals(5, state.counts.notBackedUp)
        assertEquals(listOf(failed), state.failed)
        assertEquals(LAST, state.lastRun)
        assertEquals(NEXT, state.nextCheck)
        assertEquals(BackupPhase.WAITING, state.status?.phase)
        assertEquals(listOf("Camera", "Old"), state.folders.map { it.name })
        assertEquals("/InstantUpload/Camera", state.folders[0].remotePath)
        assertEquals(BackupCounts(backedUp = 10, failed = 1), state.folders[0].counts)
        assertEquals("", state.folders[1].key)
    }

    @Test
    fun theFreeUpEstimateFollowsTheKeepOptions() = runTest {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        assertEquals(FreeUpEstimate(12, 345_000_000), viewModel.state.first { it.freeUp != null }.freeUp)
        store.setFreeUpOptions(FreeUpOptions(keepFavorites = false))
        assertEquals(FreeUpEstimate(), viewModel.state.first { it.freeUp?.count == 0 }.freeUp)

        availability.developerEngine.value = false
        assertEquals(null, viewModel.state.first { !it.engineAvailable }.freeUp)
    }

    @Test
    fun theCommandsGoToTheBackup() = runTest {
        val viewModel = viewModel()

        viewModel.backUpNow()
        viewModel.pause()
        viewModel.resume()
        viewModel.retry(5)
        viewModel.turnOn()

        assertEquals(listOf("now", "pause", "resume", "backUp 5"), commands.calls)
        assertTrue(store.settings(account.id).first().wanted)
    }

    private companion object {
        const val LAST = 1_797_336_000_000L
        const val NEXT = LAST + 3_600_000L
    }
}
