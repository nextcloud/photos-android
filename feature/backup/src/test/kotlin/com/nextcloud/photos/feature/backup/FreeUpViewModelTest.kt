/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.backup.DeviceMediaRemover
import com.nextcloud.photos.core.backup.FreeUpRemoval
import com.nextcloud.photos.core.backup.FreeUpService
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.FreeUpCandidate
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.FreeUpPlan
import com.nextcloud.photos.core.model.FreeUpProgress
import com.nextcloud.photos.core.model.FreeUpTally
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The free-up screen's steps (SPEC §7.18.8): the check, the review, the last check that decides what the system is
 * asked to remove, and the result; options are stored and check again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class FreeUpViewModelTest {
    private val account =
        Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    private val store = FakeBackupSettingsStore()
    private val availability = FakeBackupAvailability().apply { developerEngine.value = true }
    private var access = MediaAccess.FULL
    private val service = FakeFreeUpService()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = FreeUpViewModel(
        accounts = FakeAccountRepository(listOf(account)),
        store = store,
        availability = availability,
        managed = object : ManagedConfigurationRepository {
            override val configuration: Flow<ManagedConfiguration> = flowOf(ManagedConfiguration())

            override fun current() = ManagedConfiguration()
        },
        permissions = { MediaPermissionState(access, location = true) },
        freeUp = service,
        remover = DeviceMediaRemover(ApplicationProvider.getApplicationContext()),
    )

    @Test
    fun checksAndOffersWhatIsSafe() {
        service.plan = FreeUpPlan(candidates(1, 2, 3), mapOf(FreeUpKeepReason.RECENT to FreeUpTally(4, 400)))

        val state = viewModel().state.value

        assertEquals(FreeUpPhase.READY, state.phase)
        assertEquals(listOf(1L, 2L, 3L), state.selected.map { it.mediaStoreId })
        assertEquals(300L, state.selectedBytes)
        assertEquals(FreeUpOptions(), service.options.last())
    }

    @Test
    fun theReviewKeepsPhotosAndOnlyTheRestIsCheckedAgain() {
        service.plan = FreeUpPlan(candidates(1, 2, 3))
        val vm = viewModel()
        vm.toggle(2)
        assertEquals(listOf(1L, 3L), vm.state.value.selected.map { it.mediaStoreId })
        vm.deselectAll()
        assertTrue(vm.state.value.selected.isEmpty())
        vm.selectAll()
        vm.toggle(2)
        // The last check finds that 3 changed meanwhile.
        service.recheck = FreeUpPlan(candidates(1), mapOf(FreeUpKeepReason.CHANGED to FreeUpTally(1, 100)))

        vm.freeUp()

        assertEquals(listOf(1L, 3L), service.rechecked.single().sorted())
        val state = vm.state.value
        assertEquals(FreeUpPhase.REMOVING, state.phase)
        assertEquals(listOf(1L), state.removal.map { it.mediaStoreId })
        assertEquals(1, state.removalRequest)

        // The system removed it.
        service.removal = FreeUpRemoval(1, 100, setOf(1))
        vm.removalFinished()

        assertEquals(FreeUpPhase.DONE, vm.state.value.phase)
        assertEquals(FreeUpResult(removed = 1, bytes = 100, changed = 1), vm.state.value.result)
        assertEquals(listOf(1L), service.removedItems.single().map { it.mediaStoreId })
    }

    @Test
    fun nothingPassesTheLastCheck() {
        service.plan = FreeUpPlan(candidates(1, 2))
        service.recheck = FreeUpPlan()
        val vm = viewModel()

        vm.freeUp()

        assertEquals(FreeUpPhase.DONE, vm.state.value.phase)
        assertEquals(FreeUpResult(0, 0, 2), vm.state.value.result)
        assertTrue("the system is not asked", service.removedItems.isEmpty())
        assertEquals(0, vm.state.value.removalRequest)
    }

    @Test
    fun aDeclinedRequestRemovesNothing() {
        service.plan = FreeUpPlan(candidates(1))
        service.recheck = FreeUpPlan(candidates(1))
        val vm = viewModel()
        vm.freeUp()
        service.removal = FreeUpRemoval(0, 0, emptySet())

        vm.removalFinished()

        assertEquals(FreeUpResult(0, 0, 0), vm.state.value.result)
    }

    @Test
    fun optionsAreStoredAndCheckAgain() {
        val vm = viewModel()
        val options = FreeUpOptions(FreeUpKeepPeriod.YEAR, keepFavorites = false)

        vm.setOptions(options)

        assertEquals(options, store.freeUpOptions.value)
        assertEquals(options, service.options.last())
        assertEquals(options, vm.state.value.options)
    }

    @Test
    fun theServerUnreachable() {
        service.failure = NetworkException(NetworkFailure.UNREACHABLE, "offline")
        val vm = viewModel()
        assertEquals(FreeUpPhase.FAILED, vm.state.value.phase)

        service.failure = null
        service.plan = FreeUpPlan(candidates(1))
        vm.check()
        assertEquals(FreeUpPhase.READY, vm.state.value.phase)
    }

    @Test
    fun notWithoutBackupOrWithOnlySomePhotos() {
        availability.developerEngine.value = false
        assertEquals(FreeUpUnavailable.BACKUP_OFF, viewModel().state.value.unavailable)

        availability.developerEngine.value = true
        access = MediaAccess.PARTIAL
        val partial = viewModel().state.value
        assertEquals(FreeUpPhase.UNAVAILABLE, partial.phase)
        assertEquals(FreeUpUnavailable.PARTIAL_ACCESS, partial.unavailable)
        assertTrue("the server is not asked", service.options.isEmpty())
    }

    private fun candidates(vararg ids: Long) = ids.map { FreeUpCandidate(item(it), bytes = 100, takenAt = it) }

    private fun item(id: Long) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        video = false,
        size = 100,
        dateTaken = id,
        dateModified = 0,
        dateAdded = 0,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = BackupState.UPLOADED,
        remotePath = "/InstantUpload/Camera/IMG_$id.jpg",
        firstSeen = 0,
        updatedAt = 0,
        rowId = id,
    )
}

/** Answers as set, and records what it was asked. */
class FakeFreeUpService : FreeUpService {
    var plan = FreeUpPlan()
    var recheck = FreeUpPlan()
    var removal = FreeUpRemoval(0, 0, emptySet())
    var failure: NetworkException? = null
    val options = mutableListOf<FreeUpOptions>()
    val rechecked = mutableListOf<List<Long>>()
    val removedItems = mutableListOf<List<BackupLedgerItem>>()

    override suspend fun estimate(account: AccountId, options: FreeUpOptions) =
        FreeUpEstimate(plan.candidates.size, plan.bytes)

    override suspend fun plan(
        account: Account,
        options: FreeUpOptions,
        progress: (FreeUpProgress) -> Unit,
    ): FreeUpPlan {
        this.options += options
        failure?.let { throw it }
        progress(FreeUpProgress.Listing(1, 1))
        return plan
    }

    override suspend fun recheck(
        account: Account,
        mediaStoreIds: Collection<Long>,
        options: FreeUpOptions,
        progress: (FreeUpProgress) -> Unit,
    ): FreeUpPlan {
        rechecked += mediaStoreIds.toList()
        failure?.let { throw it }
        return recheck
    }

    override suspend fun removed(account: AccountId, candidates: Collection<BackupLedgerItem>): FreeUpRemoval {
        removedItems += candidates.toList()
        return removal
    }
}
