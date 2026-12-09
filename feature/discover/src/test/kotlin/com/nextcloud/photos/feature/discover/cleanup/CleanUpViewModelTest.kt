/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.cleanup.CleanupRepository
import com.nextcloud.photos.core.data.cleanup.DuplicateSet
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.testing.FakeAccountRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Clean up's choices, selection and deletes (SPEC §7.15) over a fake index and outbox. */
@OptIn(ExperimentalCoroutinesApi::class)
class CleanUpViewModelTest {
    private val accounts = FakeAccountRepository()
    private val repository = mockk<CleanupRepository>()
    private val outbox = mockk<Outbox>()
    private val a = item(1, "/Photos/a.jpg", size = 300)
    private val copy = item(2, "/Backup/a.jpg", size = 300)
    private val shot = item(3, "/Photos/Screenshot_1.png", size = 50)
    private val video = item(4, "/Photos/film.mp4", size = Cleanup.LARGE_VIDEO_SIZE + 1, mime = "video/mp4")
    private val sets = MutableStateFlow(
        listOf(
            DuplicateSet(
                Duplicates.Group("k", listOf(copy, a)),
                Duplicates.Keeper(2, Duplicates.KeepReason.OLDEST),
            ),
        ),
    )
    private val found = MutableStateFlow(Cleanup.candidates(listOf(shot, video, copy)))

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        every { repository.duplicates(any()) } returns sets
        every { repository.candidates(any()) } returns found
        coEvery { repository.albumsLosing(any(), any(), any()) } returns listOf("Trip")
        coEvery { outbox.delete(any(), any()) } returns PendingDelete(account.id, listOf(PENDING))
        coEvery { outbox.undo(any<PendingDelete>()) } returns 1
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun ReceiveTurbine<CleanUpUiState>.awaitUntil(
        predicate: (CleanUpUiState) -> Boolean,
    ): CleanUpUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun totalsCountEachFileOnce() = runTest {
        val viewModel = CleanUpViewModel(accounts, repository, outbox)
        viewModel.state.test {
            val state = awaitUntil { it.loaded }
            // The copy (300) is a duplicate and in no category here; the screenshot and the video once each.
            assertEquals(listOf(1L), state.items(CleanUpSection.DUPLICATES).map { it.fileId })
            assertEquals(300 + 50 + Cleanup.LARGE_VIDEO_SIZE + 1, state.totalBytes)
            assertEquals(listOf(4L), state.items(CleanUpSection.LARGE_VIDEOS).map { it.fileId })
            assertEquals(listOf(3L), state.items(CleanUpSection.SCREENSHOTS).map { it.fileId })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun keepingAnotherCopyDeletesTheSuggestedOneAfterConfirmation() = runTest {
        val viewModel = CleanUpViewModel(accounts, repository, outbox)
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.keep("k", 1)
            val chosen = awaitUntil { it.duplicates?.single()?.keptId == 1L }
            assertTrue(chosen.duplicates!!.single().userChose)
            viewModel.askDeleteCopies("k")
            val asking = awaitUntil { it.confirm != null }
            assertEquals(listOf(2L), asking.confirm!!.items.map { it.fileId })
            assertEquals(listOf("Trip"), asking.confirm!!.albums)
            viewModel.confirmDelete()
            val deleted = awaitUntil { it.deleted != null }
            assertNull(deleted.confirm)
            coVerify { outbox.delete(any(), listOf(2L)) }
            viewModel.undoDelete()
            assertNull(awaitUntil { it.deleted == null }.deleted)
            coVerify { outbox.undo(deleted.deleted!!.pending) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun selectAllAndDeleteASection() = runTest {
        val viewModel = CleanUpViewModel(accounts, repository, outbox)
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.toggleAll(CleanUpSection.SCREENSHOTS)
            assertEquals(setOf(3L), awaitUntil { it.selection.isNotEmpty() }.selection)
            viewModel.toggleAll(CleanUpSection.SCREENSHOTS)
            assertTrue(awaitUntil { it.selection.isEmpty() }.selection.isEmpty())
            viewModel.toggle(4)
            awaitUntil { it.selection == setOf(4L) }
            viewModel.askDeleteSelection(CleanUpSection.LARGE_VIDEOS)
            assertEquals(Cleanup.LARGE_VIDEO_SIZE + 1, awaitUntil { it.confirm != null }.confirm!!.bytes)
            viewModel.dismissConfirm()
            val dismissed = awaitUntil { it.confirm == null }
            assertFalse(dismissed.selection.isEmpty())
            viewModel.askDeleteSelection(CleanUpSection.LARGE_VIDEOS)
            awaitUntil { it.confirm != null }
            viewModel.confirmDelete()
            awaitUntil { it.deleted != null && it.selection.isEmpty() }
            coVerify { outbox.delete(any(), listOf(4L)) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** A file that is gone from the index (deleted elsewhere) leaves the selection. */
    @Test
    fun selectionFollowsTheIndex() = runTest {
        val viewModel = CleanUpViewModel(accounts, repository, outbox)
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.toggle(3)
            awaitUntil { it.selection == setOf(3L) }
            found.value = Cleanup.candidates(listOf(video))
            assertTrue(awaitUntil { it.items(CleanUpSection.SCREENSHOTS).isEmpty() }.selection.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    private companion object {
        const val PENDING = 7L
    }
}
